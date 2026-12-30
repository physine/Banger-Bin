package org.schabi.newpipe.music.commands

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.music.data.MusicPreferences
import org.schabi.newpipe.music.data.MusicRepository
import org.schabi.newpipe.music.data.db.DOWNLOADING
import org.schabi.newpipe.music.data.db.DOWNLOAD_QUEUED
import org.schabi.newpipe.music.data.db.CommandHistoryEntity
import org.schabi.newpipe.music.data.db.MetadataSource
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.PlaylistEntity
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.MetadataNormalizer
import org.schabi.newpipe.music.data.library.VersionTagJson
import org.schabi.newpipe.music.discovery.DiscoveryEntry
import org.schabi.newpipe.music.discovery.DiscoveryEntryType
import org.schabi.newpipe.music.discovery.DiscoveryMatch
import org.schabi.newpipe.music.discovery.DiscoveryOwnership
import org.schabi.newpipe.music.discovery.DiscoveryRepository
import org.schabi.newpipe.music.discovery.DiscoveryVersionTags
import org.schabi.newpipe.music.enrichment.DeepSeekKeyStore
import org.schabi.newpipe.music.enrichment.DeepSeekTaxonomy
import org.schabi.newpipe.music.playback.MusicPlayerController
import org.schabi.newpipe.music.playback.PlaybackQueue
import org.schabi.newpipe.music.stream.AudioDownloadWorker
import org.schabi.newpipe.music.stream.MusicSearchRepository
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Turns an allowlisted CommandPlan into existing Banger Bin actions. It never edits the codebase,
 * never uploads audio and never invents remote ids: every track is resolved through Room or the
 * configured PipeMusicExtractor services before playback, playlist or download work begins.
 */
class CommandEngine(
    private val context: Context,
    private val db: MusicDatabase,
    private val repository: MusicRepository,
    private val search: MusicSearchRepository,
    private val preferences: MusicPreferences,
    keyStore: DeepSeekKeyStore,
    private val discovery: DiscoveryRepository,
    private val albumCatalog: AlbumCatalog = AlbumCatalog()
) {
    private val localParser = CommandLocalParser()
    private val aiPlanner = CommandAiPlanner(keyStore, preferences)
    private val historyDao = db.commandHistoryDao()
    private val playlistDao = db.playlistDao()
    private val trackDao = db.trackDao()
    private val genreDao = db.genreDao()
    private val audioFileDao = db.audioFileDao()

    // region history / parsing

    fun observeHistory(limit: Int = 8): Flow<List<CommandHistoryEntity>> =
        historyDao.observeRecent(limit)

    suspend fun recordHistory(
        rawText: String,
        transcriptSource: CommandTranscriptSource,
        plan: CommandPlan
    ): Long = historyDao.insert(
        CommandHistoryEntity(
            rawText = rawText,
            transcriptSource = transcriptSource.name,
            planJson = CommandPlanJson.encode(plan)
        )
    )

    suspend fun markExecuted(historyId: Long) {
        if (historyId > 0) {
            historyDao.markExecuted(historyId)
        }
    }

    suspend fun clearHistory() = historyDao.clear()

    /**
     * Resolves a song tapped on the online artist page through the same local-first search and
     * materialization path as commands. Returns null when no playable match can be found.
     */
    suspend fun resolveArtistTrack(artistName: String, title: String): TrackEntity? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return null
        }
        val cleanArtist = artistName.trim()
        val plan = CommandPlan(
            intent = CommandIntent.PLAY,
            params = CommandParams(
                artist = cleanArtist.takeIf { it.isNotEmpty() },
                title = cleanTitle,
                query = listOf(cleanArtist, cleanTitle)
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
            ),
            confidence = 1f
        )
        val candidates = resolvePlaybackCandidates(plan) {}
        return materializeCandidates(candidates).firstOrNull()
    }

    /** Queues a single song from an artist/album page through the normal download pipeline. */
    suspend fun downloadArtistTrack(
        artistName: String,
        title: String,
        onProgress: (String) -> Unit = {}
    ): CommandOutcome {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return CommandOutcome("Tell me which song to download.")
        }
        val track = resolveArtistTrack(artistName, cleanTitle)
            ?: return CommandOutcome("I couldn't find \"$cleanTitle\" to download.")
        return executePreparedTracks(
            CommandPreparation.Tracks(
                tracks = listOf(preparedFromTrack(track)),
                lossless = false,
                summary = ""
            ),
            onProgress
        )
    }

    /** Resolves and queues every track of a named album from an artist/album page. */
    suspend fun downloadArtistAlbum(
        artistName: String,
        albumTitle: String,
        onProgress: (String) -> Unit = {}
    ): CommandOutcome {
        val cleanAlbum = albumTitle.trim()
        if (cleanAlbum.isEmpty()) {
            return CommandOutcome("Tell me which album to download.")
        }
        val plan = CommandPlan(
            intent = CommandIntent.DOWNLOAD_ALBUM,
            params = CommandParams(
                artist = artistName.trim().takeIf { it.isNotEmpty() },
                albums = listOf(cleanAlbum),
                rawCommand = "Download album $cleanAlbum"
            ),
            confidence = 1f
        )
        val preparation = prepareAlbumDownload(plan, onProgress)
        return when (preparation) {
            is CommandPreparationOutcome.Failed -> CommandOutcome(preparation.message)
            is CommandPreparationOutcome.Ready ->
                executeDownload(plan, preparation.preparation, onProgress)
        }
    }

    suspend fun parse(raw: String): CommandParseOutcome {
        val original = raw.trim()
        if (original.isEmpty()) {
            return CommandParseOutcome.Error("Type or say a command first.")
        }
        localParser.parse(original)?.let { return it }
        val sources = runCatching { search.services.map { it.shortName } }
            .getOrDefault(listOf("YouTube", "SoundCloud", "Bandcamp", "Local"))
        val outcome = try {
            withTimeoutOrNull(AI_TIMEOUT_MS) {
                aiPlanner.plan(
                    original,
                    CommandAiContext(
                        currentTrack = currentTrack(),
                        sources = sources,
                        installedPlugins = emptyList()
                    )
                )
            } ?: CommandParseOutcome.Error("The AI command parser took too long to answer.")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            CommandParseOutcome.Error(
                "Could not reach the AI command parser. Check your connection."
            )
        }
        if (outcome is CommandParseOutcome.NeedsAi) {
            return CommandParseOutcome.Error(outcome.message)
        }
        return outcome
    }

    fun requiresConfirmation(plan: CommandPlan): Boolean = when (plan.intent) {
        CommandIntent.UNKNOWN -> false
        CommandIntent.CREATE_PLAYLIST, CommandIntent.MIX, CommandIntent.CLEAR_QUEUE -> true
        CommandIntent.BIN_TRACK ->
            preferences.commandConfirmDestructive.value || plan.params.lossless
        CommandIntent.DELETE_TRACK, CommandIntent.DELETE_PLAYLIST ->
            preferences.commandConfirmDestructive.value || plan.confidence < 0.6f
        CommandIntent.DOWNLOAD ->
            plan.requiresConfirmation || plan.params.lossless ||
                !plan.params.playlistName.isNullOrBlank() || plan.confidence < 0.6f
        CommandIntent.DOWNLOAD_ALBUM ->
            plan.params.albums.isNotEmpty() || !plan.params.album.isNullOrBlank()
        else -> plan.requiresConfirmation || plan.confidence < 0.6f
    }

    // endregion

    // region preparation / preview

    suspend fun prepare(
        plan: CommandPlan,
        onProgress: (String) -> Unit = {}
    ): CommandPreparationOutcome = when (plan.intent) {
        CommandIntent.CREATE_PLAYLIST -> prepareCreatePlaylist(plan, onProgress)
        CommandIntent.MIX -> prepareMix(plan, onProgress)
        CommandIntent.BIN_TRACK, CommandIntent.DELETE_TRACK ->
            prepareBin(plan, onProgress)
        CommandIntent.DOWNLOAD -> prepareDownload(plan, onProgress)
        CommandIntent.DOWNLOAD_ALBUM -> prepareAlbumDownload(plan, onProgress)
        CommandIntent.DELETE_PLAYLIST -> prepareDeletePlaylist(plan, onProgress)
        CommandIntent.UNKNOWN -> CommandPreparationOutcome.Failed(
            "I couldn't map that command. Try \"play Drake\" or \"make a 30-minute gym mix\"."
        )
        else -> CommandPreparationOutcome.Ready(
            CommandPreparation.Summary(describePlan(plan))
        )
    }

    fun previewText(plan: CommandPlan, preparation: CommandPreparation): String {
        val text = when (preparation) {
            is CommandPreparation.Playlist -> when (plan.intent) {
                CommandIntent.MIX -> {
                    val detail = preparation.summary.takeIf { it.isNotBlank() }?.let { " ($it)" }
                        ?: ""
                    "Create mix playlist \"${preparation.playlistName}\" with " +
                        "${preparation.tracks.size} tracks$detail?"
                }
                else -> "Create playlist \"${preparation.playlistName}\" with " +
                    "${preparation.tracks.size} tracks?"
            }
            is CommandPreparation.Tracks -> preparation.summary
            is CommandPreparation.Albums -> preparation.summary
            is CommandPreparation.Summary -> preparation.text
        }
        return if (plan.confidence < 0.6f) "Low confidence — $text" else text
    }

    private fun describePlan(plan: CommandPlan): String {
        val target = targetLabel(plan.params)
        return when (plan.intent) {
            CommandIntent.CREATE_PLAYLIST -> "Create playlist ${plan.params.playlistName ?: target}?"
            CommandIntent.PLAY -> if (target.isBlank()) "Resume playback?" else "Play $target?"
            CommandIntent.QUEUE -> if (plan.params.queueNext) "Play next: $target?" else "Add $target to the queue?"
            CommandIntent.SEARCH -> "Search for \"$target\"?"
            CommandIntent.BIN_TRACK -> "Bin $target?"
            CommandIntent.DOWNLOAD -> "Download $target?"
            CommandIntent.LIST_ALBUMS -> "List albums by ${albumArtistFor(plan.params)}?"
            CommandIntent.DOWNLOAD_ALBUM -> {
                val albumNames = requestedAlbumNames(plan.params)
                if (albumNames.isEmpty()) {
                    "Choose albums by ${albumArtistFor(plan.params)}?"
                } else {
                    "Download ${albumNames.joinToString(", ") { "\"$it\"" }}?"
                }
            }
            CommandIntent.MIX -> "Create a mix for ${plan.params.mood ?: plan.params.genre ?: "you"}?"
            CommandIntent.FILTER_LIBRARY -> "Filter your library?"
            CommandIntent.TAG -> "Update metadata for $target?"
            CommandIntent.RADIO -> "Start radio from $target?"
            CommandIntent.SLEEP_TIMER -> if (plan.params.durationMinutes > 0) {
                "Set a sleep timer for ${plan.params.durationMinutes} minutes?"
            } else {
                "Cancel the sleep timer?"
            }
            CommandIntent.CLEAR_QUEUE -> "Clear the playback queue?"
            CommandIntent.OPEN_PLAYLIST -> "Open playlist ${plan.params.playlistName.orEmpty()}?"
            CommandIntent.RENAME_PLAYLIST -> "Rename playlist " +
                "\"${plan.params.playlistName.orEmpty()}\" to " +
                "\"${plan.params.newName.orEmpty()}\"?"
            CommandIntent.DELETE_PLAYLIST -> "Delete playlist " +
                "\"${plan.params.playlistName.orEmpty()}\"?"
            CommandIntent.ADD_TO_PLAYLIST -> "Add $target to playlist " +
                "\"${plan.params.playlistName.orEmpty()}\"?"
            CommandIntent.REMOVE_FROM_PLAYLIST -> "Remove $target from playlist " +
                "\"${plan.params.playlistName.orEmpty()}\"?"
            CommandIntent.ADD_TRACK -> "Add $target to your library?"
            CommandIntent.EDIT_TRACK -> "Edit $target?"
            CommandIntent.DELETE_TRACK -> "Delete $target?"
            CommandIntent.UNKNOWN -> "I couldn't map that command."
            else -> "Run ${plan.intent.name}?"
        }
    }

    // endregion

    // region execution

    suspend fun execute(
        plan: CommandPlan,
        preparation: CommandPreparation? = null,
        onProgress: (String) -> Unit = {}
    ): CommandOutcome {
        if (plan.intent == CommandIntent.UNKNOWN) {
            return CommandOutcome(
                "I couldn't map that command. Try \"play Drake\" or \"make a 30-minute gym mix\"."
            )
        }
        return try {
            when (plan.intent) {
                CommandIntent.CREATE_PLAYLIST, CommandIntent.MIX ->
                    executePlaylist(plan, preparation, onProgress)
                CommandIntent.BIN_TRACK, CommandIntent.DELETE_TRACK ->
                    executeBin(plan, preparation, onProgress)
                CommandIntent.DOWNLOAD, CommandIntent.DOWNLOAD_ALBUM ->
                    executeDownload(plan, preparation, onProgress)
                CommandIntent.LIST_ALBUMS -> executeListAlbums(plan, onProgress)
                CommandIntent.OPEN_PLAYLIST -> executeOpenPlaylist(plan)
                CommandIntent.RENAME_PLAYLIST -> executeRenamePlaylist(plan)
                CommandIntent.DELETE_PLAYLIST -> executeDeletePlaylist(plan)
                CommandIntent.ADD_TO_PLAYLIST -> executeAddToPlaylist(plan, onProgress)
                CommandIntent.REMOVE_FROM_PLAYLIST -> executeRemoveFromPlaylist(plan)
                CommandIntent.ADD_TRACK -> executeAddTrack(plan, onProgress)
                CommandIntent.EDIT_TRACK -> executeEditTrack(plan)
                CommandIntent.PLAY -> executePlay(plan, onProgress)
                CommandIntent.QUEUE -> executeQueue(plan, onProgress)
                CommandIntent.SEARCH -> executeSearch(plan)
                CommandIntent.FILTER_LIBRARY -> executeFilterLibrary(plan)
                CommandIntent.TAG -> executeTag(plan)
                CommandIntent.RADIO -> executeRadio(plan, onProgress)
                CommandIntent.SLEEP_TIMER -> executeSleepTimer(plan)
                CommandIntent.PAUSE -> executePause()
                CommandIntent.RESUME -> executeResume()
                CommandIntent.NEXT -> executeNext()
                CommandIntent.PREVIOUS -> executePrevious()
                CommandIntent.STOP -> executeStop()
                CommandIntent.CLEAR_QUEUE -> executeClearQueue()
                CommandIntent.VOLUME -> executeVolume(plan)
                CommandIntent.MUTE -> executeMute(plan)
                CommandIntent.SHUFFLE -> executeShuffle(plan)
                CommandIntent.REPEAT -> executeRepeat(plan)
                CommandIntent.LIKE -> executeLike(plan, like = true)
                CommandIntent.UNLIKE -> executeLike(plan, like = false)
                CommandIntent.UNKNOWN -> CommandOutcome("I couldn't map that command.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Command failed (${error.javaClass.simpleName})")
            CommandOutcome("That command failed (${error.javaClass.simpleName}).")
        }
    }

    // endregion

    // region playlist / mix

    private suspend fun prepareCreatePlaylist(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandPreparationOutcome {
        val params = plan.params
        val requested = DiscoveryVersionTags.normalize(params.versionTags)
        val excluded = expandTags(params.excludeVersionTags)
        val playlistName = params.playlistName
        val era = params.era?.takeIf { it.isNotBlank() }
            ?: localParser.era(params.rawCommand.ifBlank { params.query.orEmpty() })
        val hasArtistTop = !params.artist.isNullOrBlank()
        if (hasArtistTop) {
            val artistInput = cleanArtistName(params.artist.orEmpty())
            onProgress("Searching $artistInput…")
            val want = (params.trackCount.takeIf { it > 0 } ?: DEFAULT_ARTIST_TOP_COUNT)
                .coerceIn(1, MAX_PLAYLIST_TRACKS)
            val local = artistLibraryTracks(artistInput, requested, excluded)
                .filter { matchesEra(it.year, era) }
            val resolvedArtist = local.firstOrNull()?.let { artistOf(it) } ?: artistInput
            val prepared = ArrayList<PreparedTrack>()
            val keys = HashSet<String>()
            local.asSequence().take(want).forEach { track ->
                val item = preparedFromTrack(track)
                if (keys.add(trackKey(item))) {
                    prepared += item
                }
            }
            if (prepared.size < want) {
                val serviceId = serviceIdForSource(params.source)
                if (serviceId != null) {
                    onProgress("Searching $resolvedArtist top songs…")
                    val external = searchArtistTopSongs(
                        artist = resolvedArtist,
                        serviceId = serviceId,
                        requested = requested,
                        excluded = excluded,
                        limit = want - prepared.size,
                        era = era
                    )
                    external.forEach { song ->
                        val item = preparedFromSong(song)
                        if (keys.add(trackKey(item))) {
                            prepared += item
                        }
                    }
                }
            }
            if (prepared.isEmpty()) {
                return CommandPreparationOutcome.Failed(
                    "I couldn't find songs for $artistInput."
                )
            }
            val topSongs = Regex("(?i)\\btop\\s+(?:songs?|tracks?)\\b")
                .containsMatchIn(params.rawCommand)
            val name = playlistName?.takeIf { it.isNotBlank() }
                ?: if (topSongs) "$resolvedArtist Top Songs" else "$resolvedArtist Playlist"
            return CommandPreparationOutcome.Ready(
                CommandPreparation.Playlist(
                    playlistName = name.take(120),
                    tracks = prepared.take(want),
                    summary = if (topSongs) {
                        "Top songs by $resolvedArtist"
                    } else {
                        "Songs by $resolvedArtist"
                    }
                )
            )
        }

        val sourceTracksRaw: List<TrackEntity> = when {
            params.query.equals("current queue", ignoreCase = true) ->
                MusicPlayerController.state.value.queue.filter { trackAllowed(it, requested, excluded) }
            params.query.equals("radio", ignoreCase = true) -> {
                val seed = currentTrack()
                if (seed == null) {
                    emptyList()
                } else {
                    radioLocalTracks(seed, requested, excluded)
                }
            }
            params.mood != null || params.durationMinutes > 0 ->
                return prepareMix(plan.copy(intent = CommandIntent.MIX), onProgress)
            params.genre != null -> genreLibraryTracks(params.genre, requested, excluded)
            params.sort.equals("LIKED", ignoreCase = true) ->
                trackDao.getFavorites().filter { trackAllowed(it, requested, excluded) }
            params.sort.equals("RECENT", ignoreCase = true) ->
                trackDao.getAll().filter { trackAllowed(it, requested, excluded) }
                    .sortedByDescending { it.addedAt }
            params.sort.equals("TOP", ignoreCase = true) ->
                trackDao.getAll().filter { trackAllowed(it, requested, excluded) }
                    .sortedWith(
                        compareByDescending<TrackEntity> { it.playCount }
                            .thenByDescending { it.lastPlayedAt }
                    )
            else -> emptyList()
        }
        val sourceTracks = if (era == null) {
            sourceTracksRaw
        } else {
            sourceTracksRaw.filter { matchesEra(it.year, era) }
        }
        if (sourceTracks.isEmpty()) {
            return CommandPreparationOutcome.Failed(
                "I couldn't find tracks for that playlist."
            )
        }
        val limit = params.trackCount.takeIf { it > 0 }?.coerceIn(1, MAX_PLAYLIST_TRACKS)
            ?: MAX_PLAYLIST_TRACKS
        val prepared = sourceTracks.take(limit).map { preparedFromTrack(it) }
        val inferredName = when {
            playlistName != null -> playlistName
            params.query.equals("current queue", ignoreCase = true) -> "Current Queue"
            params.query.equals("radio", ignoreCase = true) -> "Radio Mix"
            era != null && params.genre != null -> "$era ${params.genre}"
            era != null -> "$era Mix"
            params.genre != null -> "${params.genre} Mix"
            params.sort.equals("LIKED", ignoreCase = true) -> "Liked Songs"
            params.sort.equals("RECENT", ignoreCase = true) -> "Recently Added"
            params.sort.equals("TOP", ignoreCase = true) -> "Most Played"
            else -> "Command Playlist"
        }
        return CommandPreparationOutcome.Ready(
            CommandPreparation.Playlist(
                playlistName = inferredName.take(120),
                tracks = prepared,
                summary = "${prepared.size} local tracks"
            )
        )
    }

    private suspend fun prepareMix(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandPreparationOutcome {
        onProgress("Gathering local and discovery ideas…")
        val params = plan.params
        val requested = DiscoveryVersionTags.normalize(params.versionTags)
        val excluded = expandTags(params.excludeVersionTags)
        val candidates = ArrayList<PreparedTrack>()
        val keys = HashSet<String>()

        val feed = discovery.feed.value
        val discoveryEntries = (feed.fresh + feed.because).distinctBy { it.id }
        discoveryEntries.forEach { entry ->
            val item = preparedFromDiscoveryEntry(entry, requested, excluded) ?: return@forEach
            if (keys.add(trackKey(item))) {
                candidates += item
            }
        }

        val genreFilter = params.genre?.let { DeepSeekTaxonomy.canonicalGenre(it) ?: it }
        val moodGenres = moodGenres(params.mood)
        val local = trackDao.getAll()
            .filter { trackAllowed(it, requested, excluded) }
            .map { track ->
                val genres = genresFor(track.id)
                val genreMatch = genreFilter != null && genres.any {
                    DeepSeekTaxonomy.canonicalGenre(it) == genreFilter ||
                        it.equals(genreFilter, ignoreCase = true)
                }
                val moodMatch = moodGenres != null && genres.any {
                    DeepSeekTaxonomy.canonicalGenre(it) in moodGenres
                }
                Triple(track, genreMatch, moodMatch)
            }
            .sortedWith(
                compareByDescending<Triple<TrackEntity, Boolean, Boolean>> {
                    (if (genreFilter != null) it.second else it.third)
                }
                    .thenByDescending { it.first.playCount }
                    .thenByDescending { it.first.lastPlayedAt }
                    .thenBy { it.first.title.lowercase(Locale.ROOT) }
            )
            .map { it.first }
        local.forEach { track ->
            val item = preparedFromTrack(track)
            if (keys.add(trackKey(item))) {
                candidates += item
            }
        }

        if (candidates.isEmpty()) {
            val query = buildString {
                append(params.genre.orEmpty())
                if (params.mood != null) {
                    if (isNotEmpty()) append(' ')
                    append(params.mood)
                }
                if (requested.isNotEmpty()) {
                    if (isNotEmpty()) append(' ')
                    append(requested.joinToString(" "))
                }
                if (isEmpty()) append("music mix")
            }
            val serviceId = serviceIdForSource(params.source)
            if (serviceId != null) {
                onProgress("Searching $query…")
                val external = searchSongsForQuery(
                    query = query,
                    serviceId = serviceId,
                    requested = requested,
                    excluded = excluded,
                    limit = 10
                )
                external.forEach { song ->
                    val item = preparedFromSong(song)
                    if (keys.add(trackKey(item))) {
                        candidates += item
                    }
                }
            }
        }
        if (candidates.isEmpty()) {
            return CommandPreparationOutcome.Failed("I couldn't build a mix from your library yet.")
        }

        val targetCount = params.trackCount.takeIf { it > 0 }?.coerceIn(1, MAX_MIX_TRACKS)
        val durationGoal = params.durationMinutes.takeIf { it > 0 }?.toLong()?.times(60_000L)
        val selected = ArrayList<PreparedTrack>()
        var elapsed = 0L
        for (candidate in candidates) {
            if (targetCount != null && selected.size >= targetCount) {
                break
            }
            if (durationGoal != null && selected.isNotEmpty()) {
                if (elapsed + candidate.durationMs > durationGoal) {
                    if (elapsed >= durationGoal) {
                        break
                    }
                    continue
                }
            }
            selected += candidate
            elapsed += candidate.durationMs
            if (durationGoal != null && elapsed >= durationGoal) {
                break
            }
        }
        if (selected.isEmpty()) {
            selected += candidates.first()
            elapsed = candidates.first().durationMs
        }
        val name = params.playlistName?.takeIf { it.isNotBlank() } ?: when {
            !params.mood.isNullOrBlank() -> "${params.mood.titleCaseWords()} Mix"
            !params.genre.isNullOrBlank() -> "${params.genre} Mix"
            else -> "Discover Mix"
        }
        val summary = buildString {
            if (params.mood != null) {
                append(params.mood.titleCaseWords())
                append(" · ")
            } else if (params.genre != null) {
                append(params.genre)
                append(" · ")
            }
            if (durationGoal != null) {
                append("${params.durationMinutes} min")
                append(" · ")
            }
            append("${selected.size} tracks")
        }
        return CommandPreparationOutcome.Ready(
            CommandPreparation.Playlist(
                playlistName = name.take(120),
                tracks = selected,
                summary = summary
            )
        )
    }

    private suspend fun executePlaylist(
        plan: CommandPlan,
        preparation: CommandPreparation?,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val prepared = when (preparation) {
            is CommandPreparation.Playlist -> preparation
            else -> {
                val result = prepare(plan, onProgress)
                (result as? CommandPreparationOutcome.Ready)?.preparation
                    as? CommandPreparation.Playlist
                    ?: return CommandOutcome(
                        (result as? CommandPreparationOutcome.Failed)?.message
                            ?: "I couldn't prepare that playlist."
                    )
            }
        }
        onProgress("Creating \"${prepared.playlistName}\"…")
        val preExistingIds = HashSet<Long>()
        prepared.tracks.forEach { item ->
            val existing = when {
                item.existingTrackId != null -> repository.getTrack(item.existingTrackId)
                item.song != null -> repository.findStreamTrack(item.song.serviceId, item.song.url)
                else -> null
            }
            if (existing != null) {
                preExistingIds += existing.id
            }
        }
        val tracks = materialize(prepared.tracks)
        if (tracks.isEmpty()) {
            return CommandOutcome("No tracks could be added to \"${prepared.playlistName}\".")
        }
        val playlistId = repository.createPlaylist(prepared.playlistName)
        repository.addAllToPlaylist(playlistId, tracks.map { it.id })
        val added = playlistDao.countTracks(playlistId)
        val name = playlistDao.getById(playlistId)?.name ?: prepared.playlistName
        val createdIds = tracks.map { it.id }.filter { it !in preExistingIds }
        val shouldPlay = plan.params.playAfterCreate ||
            localParser.playsAfterCreate(plan.params.rawCommand)
        if (shouldPlay) {
            MusicPlayerController.playQueue(context, tracks, 0)
            if (plan.params.shuffle) {
                ensureShuffle()
            }
        }
        val undo: suspend () -> Unit = {
            repository.deletePlaylist(playlistId)
            if (createdIds.isNotEmpty()) {
                repository.deleteTracks(repository.getTracks(createdIds))
            }
        }
        return CommandOutcome(
            message = if (shouldPlay) {
                "Created \"$name\" with $added tracks and started playing."
            } else {
                "Created \"$name\" with $added tracks."
            },
            openPlaylistId = playlistId,
            openPlaylistAutomatically = true,
            undo = undo
        )
    }

    // endregion

    // region playlist / song CRUD

    private suspend fun prepareDeletePlaylist(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandPreparationOutcome {
        val name = plan.params.playlistName?.trim().orEmpty()
        if (name.isEmpty()) {
            return CommandPreparationOutcome.Failed("Which playlist should I delete?")
        }
        onProgress("Finding playlist \"$name\"…")
        val playlist = findPlaylistByName(name)
            ?: return CommandPreparationOutcome.Failed("I couldn't find the playlist \"$name\".")
        val count = playlistDao.getTracks(playlist.id).size
        return CommandPreparationOutcome.Ready(
            CommandPreparation.Summary(
                "Delete playlist \"${playlist.name}\" with $count tracks?"
            )
        )
    }

    private suspend fun executeOpenPlaylist(plan: CommandPlan): CommandOutcome {
        val name = plan.params.playlistName?.trim().orEmpty()
        val playlist = playlistNamed(name)
            ?: return CommandOutcome("I couldn't find the playlist \"$name\".")
        return CommandOutcome(
            message = "Opening playlist \"${playlist.name}\".",
            openPlaylistId = playlist.id,
            openPlaylistAutomatically = true
        )
    }

    private suspend fun executeRenamePlaylist(plan: CommandPlan): CommandOutcome {
        val name = plan.params.playlistName?.trim().orEmpty()
        val newName = plan.params.newName?.trim().orEmpty()
        val playlist = playlistNamed(name)
            ?: return CommandOutcome("I couldn't find the playlist \"$name\".")
        if (newName.isEmpty()) {
            return CommandOutcome("What should I rename \"${playlist.name}\" to?")
        }
        if (playlist.name == newName) {
            return CommandOutcome("That playlist is already named \"$newName\".")
        }
        repository.renamePlaylist(playlist.id, newName)
        val undo: suspend () -> Unit = {
            repository.renamePlaylist(playlist.id, playlist.name)
        }
        return CommandOutcome(
            message = "Renamed playlist \"${playlist.name}\" to \"$newName\".",
            undo = undo
        )
    }

    private suspend fun executeDeletePlaylist(plan: CommandPlan): CommandOutcome {
        val name = plan.params.playlistName?.trim().orEmpty()
        val playlist = playlistNamed(name)
            ?: return CommandOutcome("I couldn't find the playlist \"$name\".")
        val trackIds = playlistDao.getTracks(playlist.id).map { it.id }
        val playlistName = playlist.name
        repository.deletePlaylist(playlist.id)
        val undo: suspend () -> Unit = {
            val newId = repository.createPlaylist(playlistName)
            val existing = repository.getTracks(trackIds).map { it.id }
            if (existing.isNotEmpty()) {
                repository.addAllToPlaylist(newId, existing)
            }
        }
        return CommandOutcome(
            message = "Deleted playlist \"$playlistName\".",
            undo = undo
        )
    }

    private data class CrudTrackSelection(
        val tracks: List<TrackEntity>,
        val createdIds: Set<Long>
    )

    private suspend fun selectCrudTracks(
        plan: CommandPlan,
        onProgress: (String) -> Unit,
        defaultLimit: Int = 1
    ): CrudTrackSelection? {
        val params = plan.params
        val limit = params.trackCount.takeIf { it > 0 }
            ?.coerceIn(1, MAX_CRUD_TRACKS) ?: defaultLimit
        val current = currentTrack()
        val candidates = if (isCurrentOnly(params) && current != null) {
            listOf(current.toPlaybackCandidate())
        } else {
            resolvePlaybackCandidates(plan, onProgress)
        }
        if (candidates.isEmpty()) {
            return null
        }
        val selected = candidates.take(limit)
        val preExistingIds = HashSet<Long>()
        selected.forEach { candidate ->
            val existing = candidate.track
                ?: candidate.song?.let { repository.findStreamTrack(it.serviceId, it.url) }
            if (existing != null) {
                preExistingIds += existing.id
            }
        }
        val tracks = materializeCandidates(selected)
        if (tracks.isEmpty()) {
            return null
        }
        return CrudTrackSelection(
            tracks = tracks,
            createdIds = tracks.map { it.id }.filter { it !in preExistingIds }.toSet()
        )
    }

    private suspend fun executeAddToPlaylist(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val name = plan.params.playlistName?.trim().orEmpty()
        val playlist = playlistNamed(name)
            ?: return CommandOutcome("I couldn't find the playlist \"$name\".")
        val selection = selectCrudTracks(plan, onProgress)
            ?: return missingPlaybackOutcome(plan)
        val existingIds = playlistDao.getTracks(playlist.id).mapTo(HashSet()) { it.id }
        val toAdd = selection.tracks.filter { it.id !in existingIds }
        if (toAdd.isEmpty()) {
            return CommandOutcome("Those tracks are already in \"${playlist.name}\".")
        }
        repository.addAllToPlaylist(playlist.id, toAdd.map { it.id })
        val createdIds = toAdd.map { it.id }.filter { it in selection.createdIds }
        val undo: suspend () -> Unit = {
            toAdd.forEach { repository.removeFromPlaylist(playlist.id, it.id) }
            if (createdIds.isNotEmpty()) {
                repository.deleteTracks(repository.getTracks(createdIds))
            }
        }
        val message = if (toAdd.size == 1) {
            "Added \"${toAdd.first().title}\" to \"${playlist.name}\"."
        } else {
            "Added ${toAdd.size} tracks to \"${playlist.name}\"."
        }
        return CommandOutcome(
            message = message,
            openPlaylistId = playlist.id,
            undo = undo
        )
    }

    private suspend fun executeRemoveFromPlaylist(plan: CommandPlan): CommandOutcome {
        val name = plan.params.playlistName?.trim().orEmpty()
        val playlist = playlistNamed(name)
            ?: return CommandOutcome("I couldn't find the playlist \"$name\".")
        val pool = playlistDao.getTracks(playlist.id)
        val current = currentTrack()
        val matches = if (
            isCurrentOnly(plan.params) &&
            current != null &&
            pool.any { it.id == current.id }
        ) {
            listOf(current)
        } else {
            matchTracksInPool(plan, pool)
        }
        val limit = plan.params.trackCount.takeIf { it > 0 }
            ?.coerceIn(1, MAX_CRUD_TRACKS) ?: 1
        val toRemove = matches.take(limit)
        if (toRemove.isEmpty()) {
            return CommandOutcome(
                "I couldn't find that track in \"${playlist.name}\"."
            )
        }
        toRemove.forEach { repository.removeFromPlaylist(playlist.id, it.id) }
        val undo: suspend () -> Unit = {
            repository.addAllToPlaylist(playlist.id, toRemove.map { it.id })
        }
        val message = if (toRemove.size == 1) {
            "Removed \"${toRemove.first().title}\" from \"${playlist.name}\"."
        } else {
            "Removed ${toRemove.size} tracks from \"${playlist.name}\"."
        }
        return CommandOutcome(
            message = message,
            openPlaylistId = playlist.id,
            undo = undo
        )
    }

    private suspend fun executeAddTrack(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val playlistName = plan.params.playlistName?.takeIf { it.isNotBlank() }
        val playlist = if (playlistName != null) {
            playlistNamed(playlistName)
                ?: return CommandOutcome("I couldn't find the playlist \"$playlistName\".")
        } else {
            null
        }
        val selection = selectCrudTracks(plan, onProgress)
            ?: return missingPlaybackOutcome(plan)
        val createdIds = selection.createdIds
        if (playlist != null) {
            val existingIds = playlistDao.getTracks(playlist.id).mapTo(HashSet()) { it.id }
            val toAdd = selection.tracks.filter { it.id !in existingIds }
            if (toAdd.isNotEmpty()) {
                repository.addAllToPlaylist(playlist.id, toAdd.map { it.id })
            }
            val createdAdded = toAdd.map { it.id }.filter { it in createdIds }
            if (toAdd.isEmpty() && createdIds.isEmpty()) {
                return CommandOutcome(
                    "Those tracks are already in your library and \"${playlist.name}\"."
                )
            }
            val undo: suspend () -> Unit = {
                toAdd.forEach { repository.removeFromPlaylist(playlist.id, it.id) }
                if (createdAdded.isNotEmpty()) {
                    repository.deleteTracks(repository.getTracks(createdAdded))
                }
            }
            val message = when {
                toAdd.isEmpty() -> "That track is already in \"${playlist.name}\"."
                createdAdded.isNotEmpty() && toAdd.size == 1 ->
                    "Added \"${toAdd.first().title}\" to your library and \"${playlist.name}\"."
                else -> "Added ${toAdd.size} tracks to \"${playlist.name}\"."
            }
            return CommandOutcome(
                message = message,
                openPlaylistId = playlist.id,
                undo = undo
            )
        }
        if (createdIds.isEmpty()) {
            val titles = selection.tracks.joinToString(", ") { "\"${it.title}\"" }
            return CommandOutcome("Already in your library: $titles.")
        }
        val createdList = createdIds.toList()
        val undo: suspend () -> Unit = {
            repository.deleteTracks(repository.getTracks(createdList))
        }
        val message = if (createdList.size == 1) {
            "Added \"${selection.tracks.first().title}\" to your library."
        } else {
            "Added ${createdList.size} tracks to your library."
        }
        return CommandOutcome(message = message, undo = undo)
    }

    private suspend fun executeEditTrack(plan: CommandPlan): CommandOutcome {
        val params = plan.params
        val track = if (isCurrentOnly(params)) {
            currentTrack()
        } else {
            findLibraryMatches(plan).firstOrNull()
        } ?: return CommandOutcome("I couldn't find that song in your library.")
        val oldGenres = genreDao.namesForTrack(track.id)
        var updated = track
        val changed = ArrayList<String>()
        val newTitle = params.newTitle?.trim()?.takeIf { it.isNotEmpty() }
        if (newTitle != null && newTitle != updated.title) {
            updated = updated.copy(
                title = newTitle,
                rawTitle = newTitle,
                cleanTitle = newTitle
            )
            changed += "title"
        }
        val newArtist = params.newArtist?.trim()?.takeIf { it.isNotEmpty() }
        if (newArtist != null && newArtist != updated.artist) {
            updated = updated.copy(
                artist = newArtist,
                primaryArtistName = newArtist,
                uploaderOrLabel = null
            )
            changed += "artist"
        }
        val newAlbum = params.newAlbum?.trim()
        if (newAlbum != null && newAlbum != updated.album) {
            updated = updated.copy(album = newAlbum)
            changed += "album"
        }
        if (params.newVersionTags.isNotEmpty()) {
            val normalized = DiscoveryVersionTags.normalize(params.newVersionTags)
            val json = VersionTagJson.encode(normalized.toList())
            if (json != updated.versionTagsJson) {
                updated = updated.copy(versionTagsJson = json)
                changed += "version tags"
            }
        }
        if (changed.isNotEmpty()) {
            updated = updated.copy(
                metadataSource = MetadataSource.MANUAL,
                needsEnrichment = false,
                needsReview = false,
                metadataConfidence = 1f
            )
        }
        val newGenre = params.newGenre?.trim()?.takeIf { it.isNotEmpty() }?.let { value ->
            DeepSeekTaxonomy.canonicalGenre(value) ?: value
        }
        val favorite = params.newFavorite
        val favoriteChanged = favorite != null && favorite != track.isFavorite
        if (updated == track && newGenre == null && !favoriteChanged) {
            return CommandOutcome("No changes were needed for \"${track.title}\".")
        }
        if (updated != track) {
            repository.updateTrack(updated)
        }
        if (newGenre != null) {
            repository.setManualGenres(track.id, listOf(newGenre))
            changed += "genre"
        }
        if (favoriteChanged) {
            repository.setFavorite(track.id, favorite!!)
            changed += "favorite"
        }
        val undo: suspend () -> Unit = {
            if (updated != track) {
                repository.updateTrack(track)
            }
            if (newGenre != null) {
                repository.setManualGenres(track.id, oldGenres)
            }
            if (favoriteChanged) {
                repository.setFavorite(track.id, track.isFavorite)
            }
        }
        val summary = if (changed.isEmpty()) "metadata" else changed.joinToString(", ")
        return CommandOutcome(
            message = "Updated \"${track.title}\" ($summary).",
            undo = undo
        )
    }

    private suspend fun playlistNamed(name: String?): PlaylistEntity? {
        val clean = name?.trim().orEmpty()
        return if (clean.isEmpty()) null else findPlaylistByName(clean)
    }

    private fun matchTracksInPool(
        plan: CommandPlan,
        pool: List<TrackEntity>
    ): List<TrackEntity> {
        val params = plan.params
        val requested = DiscoveryVersionTags.normalize(params.versionTags)
        val excluded = expandTags(params.excludeVersionTags)
        return pool.asSequence()
            .filter { trackAllowed(it, requested, excluded) }
            .map { it to libraryScore(it, params) }
            .filter { it.second >= LIBRARY_MATCH_THRESHOLD }
            .sortedWith(
                compareByDescending<Pair<TrackEntity, Double>> { it.second }
                    .thenByDescending { it.first.playCount }
                    .thenByDescending { it.first.lastPlayedAt }
                    .thenBy { it.first.title.lowercase(Locale.ROOT) }
            )
            .map { it.first }
            .distinctBy { it.id }
            .toList()
    }

    // endregion

    // region bin / download

    private suspend fun prepareBin(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandPreparationOutcome {
        onProgress("Finding the track to bin…")
        val tracks = resolveExplicitTargets(plan, limit = 1)
        if (tracks.isEmpty()) {
            return CommandPreparationOutcome.Failed("I couldn't find that track in your Bin.")
        }
        val lossless = plan.params.lossless
        val summary = buildString {
            append("Bin \"${tracks.first().title}\" by \"${tracks.first().artist}\"")
            if (lossless) {
                append(" and download the lossless version")
            }
            append('?')
        }
        return CommandPreparationOutcome.Ready(
            CommandPreparation.Tracks(
                tracks = tracks.map { preparedFromTrack(it) },
                lossless = lossless,
                summary = summary
            )
        )
    }

    private suspend fun executeBin(
        plan: CommandPlan,
        preparation: CommandPreparation?,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val tracks: List<TrackEntity>
        val lossless: Boolean
        if (preparation is CommandPreparation.Tracks) {
            tracks = materialize(preparation.tracks)
            lossless = preparation.lossless
        } else {
            val result = prepareBin(plan, onProgress)
            if (result is CommandPreparationOutcome.Failed) {
                return CommandOutcome(result.message)
            }
            val ready = (result as CommandPreparationOutcome.Ready).preparation
                as? CommandPreparation.Tracks ?: return CommandOutcome("I couldn't bin that track.")
            tracks = materialize(ready.tracks)
            lossless = ready.lossless
        }
        if (tracks.isEmpty()) {
            return CommandOutcome("I couldn't find that track in your Bin.")
        }
        runCatching {
            MusicPlayerController.removeTracksFromQueue(context, tracks.map { it.id })
        }
        val sources = tracks.toList()
        repository.deleteTracks(tracks)
        val binned = sources.joinToString(", ") { "\"${it.title}\"" }
        val message = buildString {
            append("Binned $binned.")
            if (lossless) {
                append(' ')
                sources.forEach { source ->
                    append(downloadLossless(source, onProgress))
                    append(' ')
                }
            }
        }.trim()
        return CommandOutcome(message = message)
    }

    private suspend fun prepareDownload(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandPreparationOutcome {
        if (plan.intent == CommandIntent.DOWNLOAD_ALBUM) {
            return prepareAlbumDownload(plan, onProgress)
        }
        val params = plan.params
        val playlistName = params.playlistName?.takeIf { it.isNotBlank() }
        var tracks: List<TrackEntity> = emptyList()
        if (playlistName != null) {
            onProgress("Finding playlist \"$playlistName\"…")
            val playlist = findPlaylistByName(playlistName)
                ?: return CommandPreparationOutcome.Failed("I couldn't find the playlist \"$playlistName\".")
            tracks = playlistDao.getTracks(playlist.id)
            if (tracks.isEmpty()) {
                return CommandPreparationOutcome.Failed("That playlist is empty.")
            }
        } else {
            tracks = resolveExplicitTargets(plan, limit = 1)
        }
        val prepared = if (tracks.isNotEmpty()) {
            tracks.map { preparedFromTrack(it) }
        } else {
            val candidates = searchPlayCandidates(plan, onProgress)
            if (candidates.isEmpty()) {
                return CommandPreparationOutcome.Failed("I couldn't find that track or playlist.")
            }
            listOf(preparedFromSong(candidates.first()))
        }
        val lossless = params.lossless
        val summary = buildString {
            if (prepared.size == 1) {
                append("Download \"${prepared.first().title}\" by \"${prepared.first().artist}\"")
            } else {
                append("Download ${prepared.size} tracks from \"${playlistName ?: "the playlist"}\"")
            }
            if (lossless) {
                append(" as lossless")
            }
            append('?')
        }
        return CommandPreparationOutcome.Ready(
            CommandPreparation.Tracks(
                tracks = prepared,
                lossless = lossless,
                summary = summary
            )
        )
    }

    private suspend fun prepareAlbumDownload(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandPreparationOutcome {
        val artist = albumArtistFor(plan.params)
        val names = requestedAlbumNames(plan.params)
        if (artist.isBlank()) {
            return CommandPreparationOutcome.Failed("Tell me which artist's albums to download.")
        }
        if (names.isEmpty()) {
            return CommandPreparationOutcome.Failed(
                "Tell me which albums to download, or ask me to show albums by $artist."
            )
        }
        return try {
            onProgress("Looking up albums by $artist…")
            val known = albumCatalog.albumsByArtist(artist, limit = 100)
            if (known.isEmpty()) {
                return CommandPreparationOutcome.Failed("I couldn't find albums by $artist.")
            }
            val missing = ArrayList<String>()
            val matched = ArrayList<CommandAlbum>()
            for (name in names) {
                val album = albumCatalog.findAlbum(artist, name, known)
                if (album == null) {
                    missing += name
                } else if (matched.none { it.id == album.id }) {
                    matched += album
                }
            }
            if (matched.isEmpty()) {
                return CommandPreparationOutcome.Failed(
                    "I couldn't find ${missing.joinToString(", ") { "\"$it\"" }} by $artist."
                )
            }
            if (missing.isNotEmpty()) {
                return CommandPreparationOutcome.Failed(
                    "I couldn't find ${missing.joinToString(", ") { "\"$it\"" }} by $artist."
                )
            }
            if (matched.size > MAX_ALBUMS_PER_DOWNLOAD) {
                return CommandPreparationOutcome.Failed(
                    "I can download up to $MAX_ALBUMS_PER_DOWNLOAD albums at a time."
                )
            }
            val prepared = ArrayList<PreparedAlbum>()
            for (album in matched) {
                onProgress("Reading the track list for \"${album.title}\"…")
                val tracks = albumCatalog.albumTracks(album.id)
                if (tracks.isNotEmpty()) {
                    prepared += PreparedAlbum(album, tracks)
                }
            }
            if (prepared.isEmpty()) {
                return CommandPreparationOutcome.Failed(
                    "I couldn't read the track list for those albums."
                )
            }
            val totalTracks = prepared.sumOf { it.tracks.size }
            if (totalTracks > MAX_ALBUM_TRACKS) {
                return CommandPreparationOutcome.Failed(
                    "That would be $totalTracks tracks. Choose fewer albums " +
                        "(up to $MAX_ALBUM_TRACKS tracks at a time)."
                )
            }
            val summary = if (prepared.size == 1) {
                val album = prepared.first()
                "Download \"${album.album.title}\" by ${album.album.artist} " +
                    "(${album.tracks.size} tracks)?"
            } else {
                "Download ${prepared.size} albums by $artist ($totalTracks tracks)?"
            }
            CommandPreparationOutcome.Ready(
                CommandPreparation.Albums(prepared, summary)
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Album lookup failed (${error.javaClass.simpleName})")
            CommandPreparationOutcome.Failed(
                "I couldn't reach the album catalog. Check your connection."
            )
        }
    }

    private suspend fun executeDownload(
        plan: CommandPlan,
        preparation: CommandPreparation?,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        if (plan.intent == CommandIntent.DOWNLOAD_ALBUM) {
            return executeAlbumDownload(plan, preparation, onProgress)
        }
        val prepared = when (preparation) {
            is CommandPreparation.Tracks -> preparation
            else -> {
                val result = prepareDownload(plan, onProgress)
                if (result is CommandPreparationOutcome.Failed) {
                    return CommandOutcome(result.message)
                }
                (result as CommandPreparationOutcome.Ready).preparation
                    as? CommandPreparation.Tracks
                    ?: return CommandOutcome("I couldn't prepare that download.")
            }
        }
        return executePreparedTracks(prepared, onProgress)
    }

    private suspend fun executePreparedTracks(
        prepared: CommandPreparation.Tracks,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val tracks = materialize(prepared.tracks)
        if (tracks.isEmpty()) {
            return CommandOutcome("I couldn't find that track or playlist.")
        }
        if (prepared.lossless) {
            val messages = tracks.map { track -> downloadLossless(track, onProgress) }
            return CommandOutcome(messages.joinToString(" "))
        }
        val queuedIds = ArrayList<Long>()
        var already = 0
        var noSource = 0
        for (track in tracks) {
            if (repository.hasLocalSource(track)) {
                already++
                continue
            }
            if (track.remoteUrl.isNullOrBlank()) {
                noSource++
                continue
            }
            if (track.downloadState == DOWNLOAD_QUEUED || track.downloadState == DOWNLOADING) {
                continue
            }
            repository.setDownloadState(track.id, DOWNLOAD_QUEUED, 0, null)
            queuedIds += track.id
        }
        if (queuedIds.isEmpty()) {
            return CommandOutcome(
                when {
                    already > 0 -> "Already downloaded."
                    noSource > 0 -> "Those tracks have no remote source to download."
                    else -> "Those downloads are already in progress."
                }
            )
        }
        if (queuedIds.size == 1) {
            AudioDownloadWorker.enqueue(context, queuedIds.first())
        } else {
            AudioDownloadWorker.enqueueBatch(context, queuedIds)
        }
        return CommandOutcome(
            "Queued ${queuedIds.size} download${if (queuedIds.size == 1) "" else "s"}."
        )
    }

    private suspend fun executeAlbumDownload(
        plan: CommandPlan,
        preparation: CommandPreparation?,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        if (requestedAlbumNames(plan.params).isEmpty()) {
            return executeListAlbums(plan, onProgress)
        }
        val albums = when (preparation) {
            is CommandPreparation.Albums -> preparation.albums
            else -> {
                val result = prepareAlbumDownload(plan, onProgress)
                when (result) {
                    is CommandPreparationOutcome.Failed -> return CommandOutcome(result.message)
                    is CommandPreparationOutcome.Ready ->
                        (result.preparation as? CommandPreparation.Albums)?.albums
                            ?: return CommandOutcome("I couldn't prepare those albums.")
                }
            }
        }
        val preparedTracks = ArrayList<PreparedTrack>()
        val seen = HashSet<String>()
        var skipped = 0
        var total = 0
        for (album in albums) {
            for (track in album.tracks) {
                total++
                val item = resolveAlbumTrack(album.album, track, onProgress)
                if (item == null) {
                    skipped++
                    continue
                }
                if (seen.add(trackKey(item))) {
                    preparedTracks += item
                }
            }
        }
        if (preparedTracks.isEmpty()) {
            return CommandOutcome("I couldn't match any tracks from those albums to a source.")
        }
        val outcome = executePreparedTracks(
            CommandPreparation.Tracks(
                tracks = preparedTracks,
                lossless = false,
                summary = ""
            ),
            onProgress
        )
        return if (skipped > 0) {
            outcome.copy(
                message = outcome.message + " Couldn't match $skipped of $total tracks."
            )
        } else {
            outcome
        }
    }

    private suspend fun resolveAlbumTrack(
        album: CommandAlbum,
        track: CommandAlbumTrack,
        onProgress: (String) -> Unit
    ): PreparedTrack? {
        val title = track.title.trim()
        if (title.isEmpty()) {
            return null
        }
        val artists = LinkedHashSet<String>()
        album.artist.trim().takeIf { it.isNotEmpty() }?.let { artists += it }
        track.artist.trim().takeIf { it.isNotEmpty() }?.let { artists += it }
        for (artist in artists) {
            onProgress("Finding \"$title\" by $artist…")
            val plan = CommandPlan(
                intent = CommandIntent.DOWNLOAD,
                params = CommandParams(
                    artist = artist,
                    title = title,
                    query = "$artist $title"
                ),
                confidence = 1f
            )
            findLibraryMatches(plan).firstOrNull()?.let { return preparedFromTrack(it) }
            val song = try {
                searchPlayCandidates(plan, onProgress).firstOrNull()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Album track search failed (${error.javaClass.simpleName})")
                null
            }
            if (song != null) {
                return preparedFromSong(song)
            }
        }
        return null
    }

    private suspend fun executeListAlbums(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val artist = albumArtistFor(plan.params)
        if (artist.isBlank()) {
            return CommandOutcome("Tell me which artist's albums you want to see.")
        }
        onProgress("Looking up albums by $artist…")
        return try {
            val albums = albumCatalog.albumsByArtist(artist)
            if (albums.isEmpty()) {
                CommandOutcome("I couldn't find albums by $artist.")
            } else {
                val name = albums.first().artist.ifBlank { artist }
                CommandOutcome(
                    message = "Found ${albums.size} albums by $name.",
                    albums = albums,
                    albumPrompt = "Albums by $name"
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Album listing failed (${error.javaClass.simpleName})")
            CommandOutcome("I couldn't reach the album catalog. Check your connection.")
        }
    }

    private fun albumArtistFor(params: CommandParams): String =
        params.artist?.trim()?.takeIf { it.isNotEmpty() }
            ?: params.query?.trim().orEmpty()

    private fun requestedAlbumNames(params: CommandParams): List<String> {
        val names = if (params.albums.isNotEmpty()) {
            params.albums
        } else {
            listOfNotNull(params.album)
        }
        return names.map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("all", ignoreCase = true) }
            .distinctBy { MetadataNormalizer.normalizeTitle(it) }
    }

    private suspend fun downloadLossless(
        source: TrackEntity,
        onProgress: (String) -> Unit
    ): String {
        val stillInLibrary = repository.getTrack(source.id) != null
        if (stillInLibrary && isLosslessTrack(source)) {
            return "\"${source.title}\" is already lossless."
        }
        val localCopy = findLocalLosslessCopy(source)
        if (localCopy != null) {
            return "A lossless copy of \"${source.title}\" is already in your Bin."
        }
        onProgress("Searching Bandcamp for a lossless version of \"${source.title}\"…")
        val song = searchBandcampMatch(source)
            ?: return "No lossless source found for \"${source.title}\"."
        val track = ensureSong(song) ?: return "Could not prepare the lossless download."
        if (repository.hasLocalSource(track)) {
            return "\"${track.title}\" is already downloaded."
        }
        if (track.downloadState != DOWNLOAD_QUEUED && track.downloadState != DOWNLOADING) {
            repository.setDownloadState(track.id, DOWNLOAD_QUEUED, 0, null)
            AudioDownloadWorker.enqueue(context, track.id)
        }
        return "Queued lossless download: \"${track.title}\" by \"${track.artist}\"."
    }

    private suspend fun findLocalLosslessCopy(source: TrackEntity): TrackEntity? {
        val sourceTags = DiscoveryVersionTags.fromTrack(source)
        var best: TrackEntity? = null
        var bestScore = 0.0
        for (track in trackDao.getAll()) {
            if (track.id == source.id) {
                continue
            }
            if (!DiscoveryVersionTags.same(DiscoveryVersionTags.fromTrack(track), sourceTags)) {
                continue
            }
            if (!isLosslessTrack(track)) {
                continue
            }
            val title = DiscoveryMatch.titleSimilarity(source.title, track.title)
            val artist = DiscoveryMatch.artistSimilarity(
                artistOf(source),
                artistOf(track),
                track.title
            )
            if (title >= 0.65 && artist >= 0.5 && title + artist > bestScore) {
                best = track
                bestScore = title + artist
            }
        }
        return best
    }

    private suspend fun searchBandcampMatch(source: TrackEntity): CommandSong? {
        val query = "${artistOf(source)} ${source.title}".trim()
        val items = safeSearch(SERVICE_BANDCAMP, query, 8)
        val requested = DiscoveryVersionTags.fromTrack(source)
        val sourceDuration = source.durationMs.takeIf { it > 0 }?.div(1000)
        val best = items.mapNotNull { item ->
            val tags = DiscoveryVersionTags.extract(item.name)
            if (!tagsAllowed(tags, requested, emptySet())) {
                return@mapNotNull null
            }
            val score = DiscoveryMatch.score(
                candidateTitle = source.title,
                candidateArtist = artistOf(source),
                candidateDurationSec = sourceDuration,
                resultTitle = item.name.orEmpty(),
                resultArtist = item.uploaderName.orEmpty(),
                resultDurationSec = item.duration.takeIf { it > 0 }
            )
            if (score < 0.55) null else item to score
        }.maxByOrNull { it.second }?.first ?: return null
        return best.toCommandSong(SERVICE_BANDCAMP)
    }

    // endregion

    // region playback / queue / radio

    private suspend fun executePlay(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val params = plan.params
        if (params.playlistName != null) {
            val playlist = findPlaylistByName(params.playlistName)
                ?: return CommandOutcome("I couldn't find the playlist \"${params.playlistName}\".")
            val tracks = playlistDao.getTracks(playlist.id)
            if (tracks.isEmpty()) {
                return CommandOutcome("That playlist is empty.")
            }
            MusicPlayerController.playQueue(context, tracks, 0)
            if (params.shuffle) {
                ensureShuffle()
            }
            return CommandOutcome("Playing \"${playlist.name}\" (${tracks.size} tracks).")
        }
        val current = currentTrack()
        if (isCurrentOnly(params) && current != null) {
            if (!MusicPlayerController.state.value.isPlaying) {
                MusicPlayerController.toggle(context)
            }
            return CommandOutcome("Playing \"${current.title}\".")
        }
        if (targetLabel(params).isBlank()) {
            if (current == null) {
                return CommandOutcome("Nothing is playing. Try \"play Drake\" or \"search ...\".")
            }
            if (!MusicPlayerController.state.value.isPlaying) {
                MusicPlayerController.toggle(context)
            }
            return CommandOutcome("Playing \"${current.title}\".")
        }
        onProgress("Finding ${targetLabel(params)}…")
        val candidates = resolvePlaybackCandidates(plan, onProgress)
        if (candidates.isEmpty()) {
            return missingPlaybackOutcome(plan)
        }
        val choiceGroup = ambiguousChoices(candidates)
        if (choiceGroup != null) {
            return CommandOutcome(
                message = "Several songs match \"${targetLabel(params)}\".",
                choices = choiceGroup.map { it.toChoice() },
                choicePrompt = "Which one should I play?"
            )
        }
        val tracks = materializeCandidates(candidates)
        if (tracks.isEmpty()) {
            return missingPlaybackOutcome(plan)
        }
        MusicPlayerController.playQueue(context, tracks, 0)
        if (params.shuffle) {
            ensureShuffle()
        }
        val first = tracks.first()
        val message = if (tracks.size == 1) {
            "Playing \"${first.title}\" by \"${first.artist}\"."
        } else {
            "Playing \"${first.title}\" and ${tracks.size - 1} more."
        }
        return CommandOutcome(message)
    }

    private fun missingPlaybackOutcome(plan: CommandPlan): CommandOutcome {
        val target = targetLabel(plan.params)
        if (target.isBlank()) {
            return CommandOutcome("Nothing is playing right now.")
        }
        val query = searchQueryFor(plan)
        return CommandOutcome(
            message = "I couldn't find \"$target\". Try searching for it.",
            openSearchQuery = query.ifBlank { null },
            openSearchServiceId = plan.params.source?.let { serviceIdForSource(it) }
        )
    }

    private suspend fun executeQueue(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val params = plan.params
        if (params.playlistName != null) {
            val playlist = findPlaylistByName(params.playlistName)
                ?: return CommandOutcome("I couldn't find the playlist \"${params.playlistName}\".")
            val playlistTracks = playlistDao.getTracks(playlist.id)
            if (playlistTracks.isEmpty()) {
                return CommandOutcome("That playlist is empty.")
            }
            return addQueueOutcome(playlistTracks, params)
        }
        val current = currentTrack()
        if (isCurrentOnly(params) && current != null) {
            return addQueueOutcome(listOf(current), params)
        }
        val candidates = resolvePlaybackCandidates(plan, onProgress)
        if (candidates.isEmpty()) {
            return CommandOutcome("I couldn't find anything to queue.")
        }
        val choiceGroup = ambiguousChoices(candidates)
        if (choiceGroup != null) {
            return CommandOutcome(
                message = "Several songs match \"${targetLabel(params)}\".",
                choices = choiceGroup.map { it.toChoice() },
                choicePrompt = "Which one should I queue?"
            )
        }
        val tracks = materializeCandidates(candidates)
        if (tracks.isEmpty()) {
            return CommandOutcome("I couldn't find anything to queue.")
        }
        return addQueueOutcome(tracks, params)
    }

    private fun addQueueOutcome(
        tracks: List<TrackEntity>,
        params: CommandParams
    ): CommandOutcome {
        MusicPlayerController.addToQueue(context, tracks, playNext = params.queueNext)
        val first = tracks.first()
        return CommandOutcome(
            if (params.queueNext) {
                "Playing next: \"${first.title}\"."
            } else {
                "Added ${tracks.size} track${if (tracks.size == 1) "" else "s"} to the queue."
            }
        )
    }

    /**
     * Executes the option chosen in the 2–3 candidate sheet. External candidates are only inserted
     * into Room here, so opening the chooser never materializes unused search results.
     */
    suspend fun executeChoice(plan: CommandPlan, choice: CommandChoice): CommandOutcome {
        val track = choice.localTrackId?.let { repository.getTrack(it) }
            ?: choice.song?.let { ensureSong(it) }
            ?: return CommandOutcome("I couldn't load that choice.")
        if (plan.intent == CommandIntent.QUEUE) {
            return addQueueOutcome(listOf(track), plan.params)
        }
        MusicPlayerController.playQueue(context, listOf(track), 0)
        if (plan.params.shuffle) {
            ensureShuffle()
        }
        return CommandOutcome("Playing \"${track.title}\" by \"${track.artist}\".")
    }

    private suspend fun executeRadio(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): CommandOutcome {
        val seed = if (isCurrentOnly(plan.params)) {
            currentTrack()
        } else {
            findLibraryMatches(plan).firstOrNull()
        } ?: return CommandOutcome("Play or name a song to start radio.")
        onProgress("Building radio from \"${seed.title}\"…")
        val requested = DiscoveryVersionTags.normalize(plan.params.versionTags)
        val excluded = expandTags(plan.params.excludeVersionTags)
        val tracks = ArrayList<TrackEntity>()
        val ids = HashSet<Long>()
        tracks += seed
        ids += seed.id
        radioLocalTracks(seed, requested, excluded).forEach { track ->
            if (ids.add(track.id)) {
                tracks += track
            }
        }
        val feed = discovery.feed.value
        (feed.because + feed.fresh).distinctBy { it.id }.forEach { entry ->
            if (tracks.size >= MAX_RADIO_TRACKS) {
                return@forEach
            }
            val prepared = preparedFromDiscoveryEntry(entry, requested, excluded) ?: return@forEach
            val track = materialize(listOf(prepared)).firstOrNull() ?: return@forEach
            if (ids.add(track.id)) {
                tracks += track
            }
        }
        MusicPlayerController.playQueue(context, tracks.take(MAX_RADIO_TRACKS), 0)
        return CommandOutcome("Radio started from \"${seed.title}\" (${tracks.size} tracks).")
    }

    private data class PlaybackCandidate(
        val track: TrackEntity? = null,
        val song: CommandSong? = null,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val thumbnailUrl: String?
    ) {
        fun toChoice() = CommandChoice(
            localTrackId = track?.id,
            song = song,
            title = title,
            artist = artist,
            durationMs = durationMs,
            thumbnailUrl = thumbnailUrl
        )
    }

    private fun TrackEntity.toPlaybackCandidate() = PlaybackCandidate(
        track = this,
        title = title,
        artist = artistOf(this),
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl ?: artworkUri
    )

    private fun CommandSong.toPlaybackCandidate() = PlaybackCandidate(
        song = this,
        title = title,
        artist = artist,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl
    )

    private suspend fun resolvePlaybackCandidates(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): List<PlaybackCandidate> {
        val params = plan.params
        val requested = DiscoveryVersionTags.normalize(params.versionTags)
        val excluded = expandTags(params.excludeVersionTags)
        val albumName = params.album?.takeIf { it.isNotBlank() } ?: albumNameFromQuery(params.query)
        if (albumName != null) {
            val albumTracks = albumLibraryTracks(albumName, requested, excluded)
            if (albumTracks.isNotEmpty()) {
                return albumTracks.take(MAX_PLAY_QUEUE_TRACKS)
                    .map { it.toPlaybackCandidate() }
            }
            if (serviceIdForSource(params.source) == null) {
                return emptyList()
            }
            onProgress("Searching for album $albumName…")
            val albumPlan = plan.copy(
                params = params.copy(
                    album = null,
                    query = albumName,
                    title = null,
                    artist = null
                )
            )
            val songs = searchPlayCandidates(albumPlan, onProgress)
            return songs.take(MAX_EXTERNAL_PLAY_TRACKS).map { it.toPlaybackCandidate() }
        }
        if (!params.genre.isNullOrBlank() && !isCurrentOnly(params) &&
            params.query?.takeIf { it.isNotBlank() }?.let {
                it.equals(params.genre, ignoreCase = true) ||
                    DeepSeekTaxonomy.canonicalGenre(it) != null
            } != false
        ) {
            val genreTracks = genreLibraryTracks(params.genre, requested, excluded)
            if (genreTracks.isNotEmpty()) {
                return genreTracks.take(MAX_PLAY_QUEUE_TRACKS)
                    .map { it.toPlaybackCandidate() }
            }
        }
        val local = findLibraryMatches(plan)
        if (local.isNotEmpty()) {
            return local.take(MAX_PLAY_QUEUE_TRACKS).map { it.toPlaybackCandidate() }
        }
        if (serviceIdForSource(params.source) == null) {
            return emptyList()
        }
        onProgress("Searching for ${targetLabel(params)}…")
        val songs = searchPlayCandidates(plan, onProgress)
        return songs.take(MAX_EXTERNAL_PLAY_TRACKS).map { it.toPlaybackCandidate() }
    }

    private fun ambiguousChoices(candidates: List<PlaybackCandidate>): List<PlaybackCandidate>? =
        CommandCandidateChooser.ambiguousGroup(
            candidates = candidates,
            title = { it.title },
            artist = { it.artist }
        )

    private suspend fun materializeCandidates(
        candidates: List<PlaybackCandidate>
    ): List<TrackEntity> {
        val result = ArrayList<TrackEntity>()
        val seen = HashSet<Long>()
        candidates.forEach { candidate ->
            val track = candidate.track ?: candidate.song?.let { ensureSong(it) }
                ?: return@forEach
            if (seen.add(track.id)) {
                result += track
            }
        }
        return result
    }

    private suspend fun searchPlayCandidates(
        plan: CommandPlan,
        onProgress: (String) -> Unit
    ): List<CommandSong> {
        val params = plan.params
        val requested = DiscoveryVersionTags.normalize(params.versionTags)
        val excluded = expandTags(params.excludeVersionTags)
        val baseQuery = params.query?.takeIf { it.isNotBlank() && !isCurrentOnly(params) }
            ?: listOfNotNull(params.artist, params.title).filter { it.isNotBlank() }
                .joinToString(" ")
                .takeIf { it.isNotBlank() }
            ?: return emptyList()
        val sourceValue = params.source
        val serviceId = if (sourceValue == null) SERVICE_YOUTUBE
        else serviceIdForSource(sourceValue) ?: return emptyList()
        val tagsQuery = requested.joinToString(" ").takeIf { it.isNotBlank() }
        val query = listOf(baseQuery, tagsQuery).filterNotNull().joinToString(" ").trim()
        onProgress("Searching $baseQuery…")
        val items = safeSearch(serviceId, query, 12)
        if (items.isEmpty()) {
            val fallback = safeSearch(serviceId, baseQuery, 12)
            return scoreSearchItems(plan, fallback, requested, excluded, serviceId)
        }
        return scoreSearchItems(plan, items, requested, excluded, serviceId)
    }

    private fun scoreSearchItems(
        plan: CommandPlan,
        items: List<StreamInfoItem>,
        requested: Set<String>,
        excluded: Set<String>,
        serviceId: Int
    ): List<CommandSong> {
        val params = plan.params
        val titleHint = params.title?.takeIf { it.isNotBlank() }
        val freeTextQuery = params.query?.takeIf {
            it.isNotBlank() && !isCurrentOnly(params) && titleHint == null
        }
        return items.mapNotNull { item ->
            val tags = DiscoveryVersionTags.extract(item.name)
            if (!tagsAllowed(tags, requested, excluded)) {
                return@mapNotNull null
            }
            val title = item.name.orEmpty()
            val uploader = item.uploaderName.orEmpty()
            val durationSec = item.duration.takeIf { it > 0 }
            val score = when {
                titleHint != null -> {
                    if (!params.artist.isNullOrBlank() &&
                        !DiscoveryMatch.artistCompatible(params.artist, uploader, title)
                    ) {
                        return@mapNotNull null
                    }
                    DiscoveryMatch.score(
                        candidateTitle = titleHint,
                        candidateArtist = params.artist.orEmpty(),
                        candidateDurationSec = null,
                        resultTitle = title,
                        resultArtist = uploader,
                        resultDurationSec = durationSec
                    )
                }
                freeTextQuery != null -> {
                    val titleScore = DiscoveryMatch.titleSimilarity(freeTextQuery, title)
                    val artistScore = DiscoveryMatch.artistSimilarity(
                        freeTextQuery,
                        uploader,
                        title
                    )
                    if (titleScore < 0.5 && artistScore < 0.8) {
                        return@mapNotNull null
                    }
                    val durationScore = DiscoveryMatch.durationScore(null, durationSec)
                    0.6 * titleScore + 0.3 * artistScore + 0.1 * durationScore
                }
                !params.artist.isNullOrBlank() ->
                    DiscoveryMatch.artistSimilarity(params.artist, uploader, title)
                else -> 0.0
            }
            if (freeTextQuery == null && score < DISCOVERY_PLAY_THRESHOLD) {
                null
            } else {
                item to score
            }
        }.sortedByDescending { it.second }
            .map { it.first.toCommandSong(serviceId) }
    }

    private suspend fun searchArtistTopSongs(
        artist: String,
        serviceId: Int,
        requested: Set<String>,
        excluded: Set<String>,
        limit: Int,
        era: String?
    ): List<CommandSong> {
        if (limit <= 0) {
            return emptyList()
        }
        val out = ArrayList<CommandSong>()
        val loose = ArrayList<CommandSong>()
        val seen = HashSet<String>()
        val looseSeen = HashSet<String>()
        val tagSuffix = requested.joinToString(" ")
            .takeIf { it.isNotBlank() }
            ?.let { " $it" }
            .orEmpty()
        val eraSuffix = era?.takeIf { it.isNotBlank() }
            ?.let { " $it" }
            .orEmpty()
        val queries = listOf(
            "$artist official audio$tagSuffix$eraSuffix",
            "$artist$tagSuffix$eraSuffix",
            "$artist - Topic$tagSuffix$eraSuffix"
        )
        for (query in queries) {
            if (out.size >= limit) {
                break
            }
            val items = safeSearch(serviceId, query, 20)
            for (item in items) {
                if (out.size >= limit) {
                    break
                }
                val tags = DiscoveryVersionTags.extract(item.name)
                if (!tagsAllowed(tags, requested, excluded)) {
                    continue
                }
                val uploader = item.uploaderName.orEmpty()
                val title = item.name.orEmpty()
                val duration = item.duration
                val song = item.toCommandSong(serviceId)
                if (CommandArtistMatcher.isArtistSong(artist, title, uploader, duration)) {
                    if (seen.add(song.url)) {
                        out += song
                    }
                } else if (
                    loose.size < limit &&
                    CommandArtistMatcher.isLooseArtistSong(artist, title, uploader, duration) &&
                    looseSeen.add(song.url)
                ) {
                    loose += song
                }
            }
        }
        if (out.isNotEmpty()) {
            return out.take(limit)
        }
        return loose.take(limit)
    }

    private suspend fun searchSongsForQuery(
        query: String,
        serviceId: Int,
        requested: Set<String>,
        excluded: Set<String>,
        limit: Int
    ): List<CommandSong> {
        val items = safeSearch(serviceId, query, limit)
        return items.mapNotNull { item ->
            if (!tagsAllowed(DiscoveryVersionTags.extract(item.name), requested, excluded)) {
                return@mapNotNull null
            }
            item.toCommandSong(serviceId)
        }.take(limit)
    }

    private suspend fun radioLocalTracks(
        seed: TrackEntity,
        requested: Set<String>,
        excluded: Set<String>
    ): List<TrackEntity> {
        val genreMap = genreDao.getAllGenreNames()
            .groupBy({ it.trackId }, { it.name })
        val seedArtist = MetadataNormalizer.normalizeName(artistOf(seed))
        val seedGenres = genreMap[seed.id].orEmpty().map {
            DeepSeekTaxonomy.canonicalGenre(it) ?: it.lowercase(Locale.ROOT)
        }.toSet()
        return trackDao.getAll().asSequence()
            .filter { it.id != seed.id && trackAllowed(it, requested, excluded) }
            .map { track ->
                val sameArtist = seedArtist.isNotEmpty() &&
                    MetadataNormalizer.normalizeName(artistOf(track)) == seedArtist
                val shared = genreMap[track.id].orEmpty().count { genre ->
                    val canonical = DeepSeekTaxonomy.canonicalGenre(genre)
                        ?: genre.lowercase(Locale.ROOT)
                    canonical in seedGenres
                }
                if (sameArtist || shared > 0) {
                    track to (if (sameArtist) 10 else 0) + shared * 2
                } else {
                    null
                }
            }
            .filterNotNull()
            .sortedWith(
                compareByDescending<Pair<TrackEntity, Int>> { it.second }
                    .thenByDescending { it.first.playCount }
                    .thenByDescending { it.first.lastPlayedAt }
            )
            .map { it.first }
            .take(MAX_RADIO_TRACKS)
            .toList()
    }

    // endregion

    // region search / library / tags / controls

    private suspend fun executeSearch(plan: CommandPlan): CommandOutcome {
        val params = plan.params
        val query = params.query?.trim().orEmpty().ifBlank { targetLabel(params) }
        if (query.isBlank()) {
            return CommandOutcome("What should I search for?")
        }
        if (params.source.equals("LOCAL", ignoreCase = true)) {
            return CommandOutcome(
                message = "Showing local matches for \"$query\".",
                libraryFilter = CommandLibraryFilter.Text(query)
            )
        }
        if (params.source == null) {
            val hasLocal = trackDao.getAll().any { track ->
                CommandLibraryFilterMatcher.matches(
                    track = track,
                    filter = CommandLibraryFilter.Text(query),
                    genres = emptyList()
                )
            }
            if (hasLocal) {
                return CommandOutcome(
                    message = "Showing local matches for \"$query\". Search online for more.",
                    openSearchQuery = query,
                    openSearchServiceId = null,
                    libraryFilter = CommandLibraryFilter.Text(query)
                )
            }
        }
        val serviceId = params.source?.let { serviceIdForSource(it) }
        return CommandOutcome(
            message = "Searching for \"$query\".",
            openSearchQuery = query,
            openSearchServiceId = serviceId
        )
    }

    private fun executeFilterLibrary(plan: CommandPlan): CommandOutcome {
        val raw = (plan.params.query?.takeIf { it.isNotBlank() }
            ?: plan.params.rawCommand.orEmpty()).lowercase(Locale.ROOT)
        val filter = when {
            plan.params.lossless || raw.contains("flac") || raw.contains("lossless") ||
                raw.contains("wav") || raw.contains("alac") -> CommandLibraryFilter.Lossless
            raw.contains("missing genre") -> CommandLibraryFilter.MissingGenre
            raw.contains("liked") || raw.contains("favorite") ||
                raw.contains("favourite") -> CommandLibraryFilter.Liked
            raw.contains("artists") && (raw.contains("not played") ||
                raw.contains("haven't played") || raw.contains("havent played")) ->
                CommandLibraryFilter.ArtistsNotPlayed(
                    daysFromQuery(raw, defaultDays = 90)
                )
            raw.contains("downloaded") -> CommandLibraryFilter.DownloadedWithin(
                daysFromQuery(raw, defaultDays = 7)
            )
            else -> CommandLibraryFilter.Text(plan.params.query.orEmpty().trim())
        }
        val label = (filter as? CommandLibraryFilter.Text)?.query?.takeIf { it.isNotBlank() }
            ?.let { "Showing local matches for \"$it\"." }
            ?: "Showing ${filter.label}."
        return CommandOutcome(message = label, libraryFilter = filter)
    }

    private suspend fun executeTag(plan: CommandPlan): CommandOutcome {
        val params = plan.params
        val track = if (isCurrentOnly(params)) {
            currentTrack()
        } else {
            findLibraryMatches(plan).firstOrNull() ?: currentTrack()
        } ?: return CommandOutcome("There is no current track to tag.")
        if (!params.genre.isNullOrBlank()) {
            val oldGenres = genreDao.namesForTrack(track.id)
            val genre = DeepSeekTaxonomy.canonicalGenre(params.genre) ?: params.genre.trim()
            repository.setManualGenres(track.id, listOf(genre))
            val undo: suspend () -> Unit = {
                repository.setManualGenres(track.id, oldGenres)
            }
            return CommandOutcome(
                message = "Set the genre of \"${track.title}\" to $genre.",
                undo = undo
            )
        }
        if (params.versionTags.isNotEmpty()) {
            val oldTrack = track
            val oldTags = VersionTagJson.decode(oldTrack.versionTagsJson)
            val newTags = DiscoveryVersionTags.normalize(oldTags + params.versionTags)
            repository.updateTrack(
                oldTrack.copy(
                    versionTagsJson = VersionTagJson.encode(newTags.toList()),
                    needsEnrichment = false
                )
            )
            val undo: suspend () -> Unit = {
                repository.updateTrack(oldTrack)
            }
            return CommandOutcome(
                message = "Marked \"${track.title}\" as ${newTags.joinToString(", ")}.",
                undo = undo
            )
        }
        return CommandOutcome("Tell me which genre or version tag to set.")
    }

    private fun executeSleepTimer(plan: CommandPlan): CommandOutcome {
        if (!MusicPlayerController.state.value.hasTrack) {
            return CommandOutcome("Play something first, then I can set a sleep timer.")
        }
        val minutes = plan.params.durationMinutes
        if (minutes <= 0) {
            MusicPlayerController.setSleepTimer(context, 0)
            return CommandOutcome("Sleep timer cancelled.")
        }
        MusicPlayerController.setSleepTimer(context, minutes)
        return CommandOutcome("Sleep timer set for $minutes minutes.")
    }

    private fun executePause(): CommandOutcome {
        val state = MusicPlayerController.state.value
        if (!state.hasTrack) {
            return CommandOutcome("Nothing is playing.")
        }
        if (state.isPlaying) {
            MusicPlayerController.toggle(context)
            return CommandOutcome("Paused.")
        }
        return CommandOutcome("Playback is already paused.")
    }

    private fun executeResume(): CommandOutcome {
        val state = MusicPlayerController.state.value
        if (!state.hasTrack) {
            return CommandOutcome("Nothing is paused. Try \"play Drake\".")
        }
        if (!state.isPlaying) {
            MusicPlayerController.toggle(context)
        }
        return CommandOutcome("Resumed \"${state.current?.title.orEmpty()}\".")
    }

    private fun executeNext(): CommandOutcome {
        if (!MusicPlayerController.state.value.hasTrack) {
            return CommandOutcome("Nothing is playing.")
        }
        MusicPlayerController.next(context)
        return CommandOutcome("Next track.")
    }

    private fun executePrevious(): CommandOutcome {
        if (!MusicPlayerController.state.value.hasTrack) {
            return CommandOutcome("Nothing is playing.")
        }
        MusicPlayerController.previous(context)
        return CommandOutcome("Previous track.")
    }

    private fun executeStop(): CommandOutcome {
        if (!MusicPlayerController.state.value.hasTrack) {
            return CommandOutcome("Nothing is playing.")
        }
        MusicPlayerController.stop(context)
        return CommandOutcome("Stopped playback.")
    }

    private fun executeClearQueue(): CommandOutcome {
        val state = MusicPlayerController.state.value
        if (state.queue.isEmpty()) {
            return CommandOutcome("The queue is already empty.")
        }
        MusicPlayerController.removeTracksFromQueue(context, state.queue.map { it.id })
        return CommandOutcome("Queue cleared.")
    }

    private fun executeVolume(plan: CommandPlan): CommandOutcome {
        val current = preferences.appVolume.value
        val target = when {
            plan.params.volumePercent != null ->
                plan.params.volumePercent!!.coerceIn(0, 100) / 100f
            plan.params.query.equals("up", ignoreCase = true) ->
                (current + 0.1f).coerceAtMost(1f)
            plan.params.query.equals("down", ignoreCase = true) ->
                (current - 0.1f).coerceAtLeast(0f)
            else -> return CommandOutcome("Tell me a volume level from 0 to 100.")
        }
        preferences.setAppVolume(target)
        return CommandOutcome(
            "App volume set to ${(target * 100).roundToInt()}%."
        )
    }

    private fun executeMute(plan: CommandPlan): CommandOutcome {
        val mute = !plan.params.query.equals("off", ignoreCase = true)
        if (mute) {
            val current = preferences.appVolume.value
            if (current > 0f) {
                preferences.setAppVolumeBeforeMute(current)
            }
            preferences.setAppVolume(0f)
        } else {
            preferences.setAppVolume(preferences.appVolumeBeforeMute().coerceIn(0.1f, 1f))
        }
        return CommandOutcome(if (mute) "Muted." else "Unmuted.")
    }

    private fun executeShuffle(plan: CommandPlan): CommandOutcome {
        if (!MusicPlayerController.state.value.hasTrack) {
            return CommandOutcome("Play something first, then I can shuffle.")
        }
        val desired = !plan.params.query.equals("off", ignoreCase = true)
        if (MusicPlayerController.state.value.shuffle != desired) {
            MusicPlayerController.toggleShuffle(context)
        }
        return CommandOutcome(if (desired) "Shuffle on." else "Shuffle off.")
    }

    private fun executeRepeat(plan: CommandPlan): CommandOutcome {
        if (!MusicPlayerController.state.value.hasTrack) {
            return CommandOutcome("Play something first, then I can change repeat.")
        }
        val mode = when (plan.params.repeatMode?.uppercase(Locale.ROOT)) {
            "ONE", "THIS" -> PlaybackQueue.REPEAT_ONE
            "OFF" -> PlaybackQueue.REPEAT_OFF
            else -> PlaybackQueue.REPEAT_ALL
        }
        MusicPlayerController.setRepeatMode(context, mode)
        return CommandOutcome(
            when (mode) {
                PlaybackQueue.REPEAT_ONE -> "Repeat one."
                PlaybackQueue.REPEAT_OFF -> "Repeat off."
                else -> "Repeat all."
            }
        )
    }

    private suspend fun executeLike(plan: CommandPlan, like: Boolean): CommandOutcome {
        val track = if (isCurrentOnly(plan.params)) {
            currentTrack()
        } else {
            findLibraryMatches(plan).firstOrNull() ?: currentTrack()
        } ?: return CommandOutcome("There is no current track to like.")
        val wasFavorite = track.isFavorite
        if (wasFavorite == like) {
            return CommandOutcome(
                if (like) "Already liked \"${track.title}\"."
                else "Already not liked \"${track.title}\"."
            )
        }
        repository.setFavorite(track.id, like)
        val undo: suspend () -> Unit = {
            repository.setFavorite(track.id, wasFavorite)
        }
        return CommandOutcome(
            message = if (like) "Liked \"${track.title}\"." else "Unliked \"${track.title}\".",
            undo = undo
        )
    }

    // endregion

    // region resolution helpers

    private fun currentTrack(): TrackEntity? = MusicPlayerController.state.value.current

    private fun artistOf(track: TrackEntity): String =
        (track.primaryArtistName ?: track.artist).trim()

    private fun targetLabel(params: CommandParams): String {
        if (params.query != null && !isCurrentOnly(params) &&
            params.query != "current queue" && params.query != "radio"
        ) {
            return params.query
        }
        if (!params.playlistName.isNullOrBlank()) {
            return params.playlistName
        }
        val parts = listOfNotNull(
            params.artist?.takeIf { it.isNotBlank() },
            params.title?.takeIf { it.isNotBlank() }
        )
        if (parts.isNotEmpty()) {
            return parts.joinToString(" ")
        }
        if (!params.genre.isNullOrBlank()) {
            return params.genre
        }
        if (!params.mood.isNullOrBlank()) {
            return params.mood
        }
        return ""
    }

    private fun isCurrentOnly(params: CommandParams): Boolean {
        val query = params.query?.trim()?.lowercase(Locale.ROOT)
        if (query == "current" || query == "this" || query == "this song" ||
            query == "current track" || query == "it"
        ) {
            return true
        }
        return query.isNullOrBlank() && params.artist.isNullOrBlank() &&
            params.title.isNullOrBlank() && params.genre.isNullOrBlank() &&
            params.playlistName.isNullOrBlank()
    }

    private fun matchesEra(year: Int?, era: String?): Boolean {
        if (era.isNullOrBlank()) {
            return true
        }
        if (year == null || year <= 0) {
            return false
        }
        val clean = era.trim().lowercase(Locale.ROOT)
        if (clean.endsWith("s")) {
            val digits = clean.dropLast(1).toIntOrNull() ?: return false
            val start = if (digits < 100) {
                if (digits >= 30) 1900 + digits else 2000 + digits
            } else {
                digits
            }
            return year in start..(start + 9)
        }
        return year == clean.toIntOrNull()
    }

    private fun albumNameFromQuery(query: String?): String? {
        val trimmed = query?.trim().orEmpty()
        if (!trimmed.startsWith("album ", ignoreCase = true)) {
            return null
        }
        return trimmed.substringAfter(' ').trim().takeIf { it.isNotEmpty() }
    }

    private fun searchQueryFor(plan: CommandPlan): String {
        val params = plan.params
        val base = params.query?.takeIf { it.isNotBlank() && !isCurrentOnly(params) }
            ?: listOfNotNull(params.artist, params.title).filter { it.isNotBlank() }
                .joinToString(" ")
                .ifBlank { params.genre.orEmpty() }
                .ifBlank { params.mood.orEmpty() }
        val tags = DiscoveryVersionTags.normalize(params.versionTags).joinToString(" ")
        return listOf(base, tags).filter { it.isNotBlank() }.joinToString(" ").trim()
    }

    private fun serviceIdForSource(source: String?): Int? = when (source?.trim()?.uppercase()) {
        null, "" -> SERVICE_YOUTUBE
        "YOUTUBE" -> SERVICE_YOUTUBE
        "SOUNDCLOUD" -> SERVICE_SOUNDCLOUD
        "BANDCAMP" -> SERVICE_BANDCAMP
        "LOCAL" -> null
        else -> SERVICE_YOUTUBE
    }

    private fun cleanArtistName(value: String): String = value.trim()
        .removeSuffix("'s")
        .removeSuffix("'")
        .removeSuffix("’s")
        .trim()

    private fun expandTags(tags: Collection<String>): Set<String> {
        val normalized = DiscoveryVersionTags.normalize(tags)
        val result = LinkedHashSet<String>()
        normalized.forEach { tag ->
            result += tag
            if (tag == "Slowed + Reverb") {
                result += "Slowed"
                result += "Reverb"
            }
        }
        if (result.contains("Slowed") && result.contains("Reverb") &&
            !result.contains("Slowed + Reverb")
        ) {
            result += "Slowed + Reverb"
        }
        return result
    }

    private fun tagsAllowed(
        trackTags: Set<String>,
        requested: Set<String>,
        excluded: Set<String>
    ): Boolean {
        val normalizedTrack = DiscoveryVersionTags.normalize(trackTags)
        val normalizedRequested = DiscoveryVersionTags.normalize(requested)
        val expandedTrack = expandTags(normalizedTrack)
        val expandedExcluded = expandTags(excluded)
        if (expandedTrack.any { it in expandedExcluded }) {
            return false
        }
        if (normalizedRequested.isEmpty()) {
            return normalizedTrack.isEmpty()
        }
        return DiscoveryVersionTags.same(normalizedTrack, normalizedRequested)
    }

    private fun trackAllowed(
        track: TrackEntity,
        requested: Set<String>,
        excluded: Set<String>
    ): Boolean = tagsAllowed(DiscoveryVersionTags.fromTrack(track), requested, excluded)

    private suspend fun genresFor(trackId: Long): List<String> =
        genreDao.namesForTrack(trackId)

    private suspend fun findLibraryMatches(plan: CommandPlan): List<TrackEntity> {
        val params = plan.params
        val requested = DiscoveryVersionTags.normalize(params.versionTags)
        val excluded = expandTags(params.excludeVersionTags)
        return trackDao.getAll().asSequence()
            .filter { trackAllowed(it, requested, excluded) }
            .map { track -> track to libraryScore(track, params) }
            .filter { it.second >= LIBRARY_MATCH_THRESHOLD }
            .sortedWith(
                compareByDescending<Pair<TrackEntity, Double>> { it.second }
                    .thenByDescending { it.first.playCount }
                    .thenByDescending { it.first.lastPlayedAt }
                    .thenBy { it.first.title.lowercase(Locale.ROOT) }
            )
            .map { it.first }
            .toList()
    }

    private fun libraryScore(track: TrackEntity, params: CommandParams): Double {
        val artist = artistOf(track)
        val query = params.query?.takeIf { it.isNotBlank() && !isCurrentOnly(params) }
        val artistParam = params.artist?.takeIf { it.isNotBlank() }
        val titleParam = params.title?.takeIf { it.isNotBlank() }
        if (artistParam != null && titleParam != null &&
            !DiscoveryMatch.artistCompatible(artistParam, artist, track.title)
        ) {
            return 0.0
        }
        val scores = ArrayList<Double>(3)
        if (query != null) {
            val combined = "$artist ${track.title}"
            scores += maxOf(
                DiscoveryMatch.titleSimilarity(query, combined),
                DiscoveryMatch.titleSimilarity(query, track.title)
            )
        }
        if (artistParam != null) {
            val artistSim = DiscoveryMatch.artistSimilarity(artistParam, artist, track.title)
            scores += if (titleParam != null) {
                0.55 * DiscoveryMatch.titleSimilarity(titleParam, track.title) +
                    0.45 * artistSim
            } else {
                artistSim
            }
        } else if (titleParam != null) {
            scores += DiscoveryMatch.titleSimilarity(titleParam, track.title)
        }
        return scores.maxOrNull() ?: 0.0
    }

    private fun compactArtist(value: String): String =
        MetadataNormalizer.normalizeTitle(value).replace(" ", "")

    private suspend fun artistLibraryTracks(
        artist: String,
        requested: Set<String>,
        excluded: Set<String>
    ): List<TrackEntity> = trackDao.getAll().asSequence()
        .filter { trackAllowed(it, requested, excluded) }
        .map { track ->
            val tokenSim = DiscoveryMatch.artistSimilarity(artist, artistOf(track), track.title)
            val fuzzySim = if (
                compactArtist(artist).length >= 4 &&
                compactArtist(artistOf(track)).length >= 4
            ) {
                CommandArtistMatcher.compactNameSimilarity(artist, artistOf(track))
            } else {
                0.0
            }
            val fuzzyScore = if (fuzzySim >= ARTIST_FUZZY_THRESHOLD) fuzzySim else 0.0
            track to maxOf(tokenSim, fuzzyScore)
        }
        .filter { it.second >= ARTIST_MATCH_THRESHOLD }
        .sortedWith(
            compareByDescending<Pair<TrackEntity, Double>> { it.second }
                .thenByDescending { it.first.playCount }
                .thenByDescending { it.first.lastPlayedAt }
                .thenBy { it.first.title.lowercase(Locale.ROOT) }
        )
        .map { it.first }
        .toList()

    private suspend fun albumLibraryTracks(
        album: String,
        requested: Set<String>,
        excluded: Set<String>
    ): List<TrackEntity> {
        val target = MetadataNormalizer.normalizeName(album)
        if (target.isEmpty()) {
            return emptyList()
        }
        return trackDao.getAll().asSequence()
            .filter { trackAllowed(it, requested, excluded) }
            .filter { track ->
                val name = MetadataNormalizer.normalizeName(track.album)
                name.isNotEmpty() &&
                    (name == target || name.contains(target) || target.contains(name))
            }
            .sortedWith(
                compareByDescending<TrackEntity> { it.playCount }
                    .thenByDescending { it.lastPlayedAt }
                    .thenBy { it.album.lowercase(Locale.ROOT) }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )
            .toList()
    }

    private suspend fun genreLibraryTracks(
        genre: String,
        requested: Set<String>,
        excluded: Set<String>
    ): List<TrackEntity> {
        val canonical = DeepSeekTaxonomy.canonicalGenre(genre)
        val genreMap = genreDao.getAllGenreNames().groupBy({ it.trackId }, { it.name })
        return trackDao.getAll().asSequence()
            .filter { trackAllowed(it, requested, excluded) }
            .filter { track ->
                genreMap[track.id].orEmpty().any { name ->
                    name.equals(genre, ignoreCase = true) ||
                        (canonical != null && DeepSeekTaxonomy.canonicalGenre(name) == canonical)
                }
            }
            .sortedWith(
                compareByDescending<TrackEntity> { it.playCount }
                    .thenByDescending { it.lastPlayedAt }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )
            .toList()
    }

    private suspend fun resolveExplicitTargets(
        plan: CommandPlan,
        limit: Int
    ): List<TrackEntity> {
        val params = plan.params
        if (isCurrentOnly(params)) {
            return listOfNotNull(currentTrack()).take(limit)
        }
        return findLibraryMatches(plan).take(limit)
    }

    private suspend fun findPlaylistByName(name: String): PlaylistEntity? {
        val clean = name.trim()
        if (clean.isEmpty()) {
            return null
        }
        val all = playlistDao.getAll()
        return all.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?: all.firstOrNull { it.name.contains(clean, ignoreCase = true) }
            ?: all.firstOrNull { clean.contains(it.name, ignoreCase = true) }
    }

    private suspend fun materialize(tracks: List<PreparedTrack>): List<TrackEntity> {
        val result = ArrayList<TrackEntity>()
        val seen = HashSet<Long>()
        tracks.forEach { prepared ->
            val track = when {
                prepared.existingTrackId != null -> repository.getTrack(prepared.existingTrackId)
                prepared.song != null -> ensureSong(prepared.song)
                else -> null
            } ?: return@forEach
            if (seen.add(track.id)) {
                result += track
            }
        }
        return result
    }

    private suspend fun ensureSong(song: CommandSong): TrackEntity? = runCatching {
        repository.ensureStreamTrack(
            serviceId = song.serviceId,
            url = song.url,
            title = song.title.ifBlank { "Untitled" },
            artist = song.artist,
            durationMs = song.durationMs,
            thumbnailUrl = song.thumbnailUrl
        )
    }.getOrNull()

    private suspend fun preparedFromDiscoveryEntry(
        entry: DiscoveryEntry,
        requested: Set<String>,
        excluded: Set<String>
    ): PreparedTrack? {
        if (entry.ownership == DiscoveryOwnership.OWNED) {
            val track = entry.existingTrackId?.let { repository.getTrack(it) }
                ?: entry.localTrackId?.let { repository.getTrack(it) }
            if (track != null) {
                return if (trackAllowed(track, requested, excluded)) {
                    preparedFromTrack(track)
                } else {
                    null
                }
            }
        }
        val song = entry.resolvedSong ?: return null
        val commandSong = CommandSong(
            serviceId = song.serviceId,
            url = song.url,
            title = song.title,
            artist = song.artist,
            durationMs = song.durationMs,
            thumbnailUrl = song.thumbnailUrl ?: entry.artworkUrl
        )
        return if (tagsAllowed(DiscoveryVersionTags.extract(song.title), requested, excluded)) {
            preparedFromSong(commandSong)
        } else {
            null
        }
    }

    private fun preparedFromTrack(track: TrackEntity) = PreparedTrack(
        existingTrackId = track.id,
        title = track.title,
        artist = artistOf(track),
        durationMs = track.durationMs,
        versionTags = DiscoveryVersionTags.fromTrack(track)
    )

    private fun preparedFromSong(song: CommandSong) = PreparedTrack(
        song = song,
        title = song.title,
        artist = song.artist,
        durationMs = song.durationMs,
        versionTags = DiscoveryVersionTags.extract(song.title)
    )

    private fun trackKey(item: PreparedTrack): String = listOf(
        MetadataNormalizer.normalizeTitle(item.title),
        MetadataNormalizer.normalizeName(item.artist),
        DiscoveryVersionTags.normalize(item.versionTags).sorted().joinToString(",")
    ).joinToString("|")

    private suspend fun isLosslessTrack(track: TrackEntity): Boolean {
        if (audioFileDao.getForTrack(track.id).any { it.isLossless && !it.isQuarantined }) {
            return true
        }
        val mime = track.mimeType.orEmpty().lowercase(Locale.ROOT)
        val uri = (track.mediaUri ?: track.sourceUri).orEmpty().lowercase(Locale.ROOT)
        return mime.contains("flac") || mime.contains("wav") || mime.contains("aiff") ||
            mime.contains("alac") || uri.endsWith(".flac") || uri.endsWith(".wav") ||
            uri.endsWith(".aiff") || uri.endsWith(".aif") || uri.endsWith(".alac")
    }

    private fun moodGenres(mood: String?): Set<String>? = when (mood?.lowercase(Locale.ROOT)) {
        "gym", "party" -> setOf(
            "Hip-Hop", "UK Rap", "Drill", "Trap", "Electronic", "House",
            "Techno", "Drum & Bass", "Dubstep", "Rock", "Pop", "Metal"
        )
        "focus" -> setOf(
            "Lo-Fi", "Ambient", "Classical", "Jazz", "Acoustic", "Electronic", "Soul"
        )
        "sleep" -> setOf("Ambient", "Lo-Fi", "Classical", "Acoustic", "Soul", "Jazz")
        else -> null
    }

    private fun daysFromQuery(query: String, defaultDays: Int): Int {
        val match = Regex("(\\d+)\\s*(day|days|week|weeks|month|months)").find(query)
            ?: return defaultDays
        val value = match.groupValues[1].toIntOrNull() ?: return defaultDays
        return when {
            match.groupValues[2].startsWith("week") -> value * 7
            match.groupValues[2].startsWith("month") -> value * 30
            else -> value
        }.coerceAtLeast(1)
    }

    private suspend fun safeSearch(
        serviceId: Int,
        query: String,
        limit: Int
    ): List<StreamInfoItem> {
        if (query.isBlank()) {
            return emptyList()
        }
        return try {
            withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                search.search(serviceId, query).items.take(limit)
            } ?: emptyList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Extractor command search failed (${error.javaClass.simpleName})")
            emptyList()
        }
    }

    private fun StreamInfoItem.toCommandSong(serviceId: Int) = CommandSong(
        serviceId = serviceId,
        url = url,
        title = name.orEmpty().trim().ifBlank { "Untitled" },
        artist = uploaderName.orEmpty().trim(),
        durationMs = if (duration > 0) duration * 1000 else 0L,
        thumbnailUrl = thumbnailUrl
    )

    private fun ensureShuffle() {
        if (!MusicPlayerController.state.value.shuffle) {
            MusicPlayerController.toggleShuffle(context)
        }
    }

    // endregion

    private companion object {
        const val TAG = "MusicSearch"
        const val SERVICE_YOUTUBE = 0
        const val SERVICE_SOUNDCLOUD = 1
        const val SERVICE_BANDCAMP = 4
        const val AI_TIMEOUT_MS = 45_000L
        const val SEARCH_TIMEOUT_MS = 20_000L
        const val MAX_PLAYLIST_TRACKS = 100
        const val MAX_MIX_TRACKS = 60
        const val MAX_PLAY_QUEUE_TRACKS = 40
        const val MAX_EXTERNAL_PLAY_TRACKS = 8
        const val MAX_CRUD_TRACKS = 50
        const val MAX_ALBUMS_PER_DOWNLOAD = 8
        const val MAX_ALBUM_TRACKS = 120
        const val MAX_RADIO_TRACKS = 25
        const val DEFAULT_ARTIST_TOP_COUNT = 20
        const val LIBRARY_MATCH_THRESHOLD = 0.55
        const val DISCOVERY_PLAY_THRESHOLD = 0.5
        const val ARTIST_MATCH_THRESHOLD = 0.55
        const val ARTIST_FUZZY_THRESHOLD = 0.65
    }
}
