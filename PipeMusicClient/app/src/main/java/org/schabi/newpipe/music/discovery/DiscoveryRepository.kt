package org.schabi.newpipe.music.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.music.data.MusicPreferences
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.MetadataNormalizer
import org.schabi.newpipe.music.enrichment.DeepSeekKeyStore
import org.schabi.newpipe.music.stream.MusicSearchRepository
import java.util.Locale

/**
 * Orchestrates discovery providers, resolution, caching and the session Skip/hidden-artist
 * filters. A refresh always rebuilds local mixes from Room; remote providers only supply the
 * "Fresh for You" row. Offline refreshes keep the cached Fresh list.
 */
class DiscoveryRepository(
    private val context: Context,
    private val db: MusicDatabase,
    search: MusicSearchRepository,
    private val preferences: MusicPreferences,
    deepSeekKeyStore: DeepSeekKeyStore,
    lastFmKeyStore: LastFmKeyStore
) {
    private val store = DiscoveryStore(context)
    private val localProvider = LocalDiscoveryProvider(db)
    private val extractorProvider = ExtractorDiscoveryProvider(search)
    private val freeProvider = FreeMetadataDiscoveryProvider(
        store = store,
        lastfmApiKey = { lastFmKeyStore.read().orEmpty() }
    )
    private val plannerProvider = DeepSeekQueryPlanner(deepSeekKeyStore, preferences, store)
    private val resolver = DiscoveryResolver(db, search)
    private val refreshMutex = Mutex()
    private val skipMutex = Any()
    private var hiddenArtists: Set<String> = store.loadHiddenArtists()
    private val skippedIds = LinkedHashSet<String>()

    private val _feed = MutableStateFlow(loadDisplayedFeed())
    val feed: StateFlow<DiscoveryFeed> = _feed.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private fun loadDisplayedFeed(): DiscoveryFeed =
        store.loadFeed()?.filterHidden(store.loadHiddenArtists()) ?: DiscoveryFeed()

    fun skipEntry(entryId: String) {
        synchronized(skipMutex) {
            skippedIds += entryId
            _feed.value = _feed.value.filterHidden(hiddenArtists, skippedIds)
        }
    }

    fun hideArtist(artistName: String) {
        synchronized(skipMutex) {
            hiddenArtists = store.addHiddenArtist(artistName)
            _feed.value = _feed.value.filterHidden(hiddenArtists, skippedIds)
        }
    }

    /** Refreshes when there is no cached feed or when the cached feed is older than 8 hours. */
    suspend fun ensureFresh(currentTrack: TrackEntity? = null) {
        val current = _feed.value
        val age = System.currentTimeMillis() - current.generatedAt
        if (current.isEmpty || current.generatedAt <= 0L || age > STALE_AFTER_MS) {
            refresh(currentTrack)
        }
    }

    suspend fun refresh(
        currentTrack: TrackEntity? = null,
        forceRefresh: Boolean = false
    ): DiscoveryFeed = refreshMutex.withLock {
        _refreshing.value = true
        try {
            val primarySeed = buildSeed(currentTrack)
            val localCandidates = safeLocal(primarySeed)
            val rotationSeeds = buildRotationSeeds(primarySeed)
            val seed = rotationSeeds[store.nextRefreshIndex(rotationSeeds.size)]
            val cached = store.loadFeed()
            var fresh = emptyList<DiscoveryEntry>()
            var fromCache = false
            if (isOnline()) {
                val external = fetchExternal(seed, forceRefresh)
                val resolved = safeResolve(external)
                if (resolved.isNotEmpty()) {
                    fresh = resolved
                } else if (!cached?.fresh.isNullOrEmpty()) {
                    fresh = cached.fresh
                    fromCache = true
                }
            } else if (!cached?.fresh.isNullOrEmpty()) {
                fresh = cached.fresh
                fromCache = true
            }
            val feed = assemble(primarySeed, localCandidates, fresh, fromCache)
            val displayed = synchronized(skipMutex) {
                skippedIds.clear()
                store.saveFeed(feed)
                val visible = feed.filterHidden(hiddenArtists)
                _feed.value = visible
                visible
            }
            return@withLock displayed
        } finally {
            _refreshing.value = false
        }
    }

    private suspend fun buildSeed(currentTrack: TrackEntity?): DiscoverySeed {
        val tracks = db.trackDao().getAll()
        val stats = db.trackStatsDao().getAll().associateBy { it.trackId }
        val genresByTrack = db.genreDao().getAllGenreNames()
            .groupBy({ it.trackId }, { it.name })
        val chosen = currentTrack
            ?: tracks.maxWithOrNull(
                compareBy<TrackEntity> {
                    stats[it.id]?.lastPlayedAt ?: it.lastPlayedAt
                }.thenBy { it.addedAt }
            )
        val trackGenres = chosen?.let { genresByTrack[it.id].orEmpty() }.orEmpty()
        val genreFallback = topGenres(tracks, stats, genresByTrack)
        val genres = if (trackGenres.isNotEmpty()) trackGenres else genreFallback
        val source = chosen?.let(::sourceFor)
        val artist = chosen?.let { (it.primaryArtistName ?: it.artist).trim().takeIf(String::isNotEmpty) }
        val title = chosen?.let { it.title.ifBlank { it.rawTitle }.trim().takeIf(String::isNotEmpty) }
        return DiscoverySeed(
            trackId = chosen?.id,
            title = title,
            artist = artist,
            genres = genres,
            source = source,
            sourceUrl = chosen?.remoteUrl?.takeIf { source != null && source != DiscoverySource.LOCAL }
        )
    }

    private fun topGenres(
        tracks: List<TrackEntity>,
        stats: Map<Long, org.schabi.newpipe.music.data.db.TrackStatsEntity>,
        genresByTrack: Map<Long, List<String>>
    ): List<String> {
        val totals = LinkedHashMap<String, Pair<String, Long>>()
        tracks.forEach { track ->
            val plays = (stats[track.id]?.playCount ?: track.playCount).coerceAtLeast(0).toLong()
            genresByTrack[track.id].orEmpty()
                .distinctBy { it.lowercase(Locale.ROOT) }
                .forEach { name ->
                    val key = name.lowercase(Locale.ROOT)
                    val previous = totals[key]
                    totals[key] = (previous?.first ?: name) to ((previous?.second ?: 0L) + plays)
                }
        }
        return totals.values
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first.lowercase(Locale.ROOT) })
            .map { it.first }
            .take(3)
    }

    private fun sourceFor(track: TrackEntity): DiscoverySource? = when {
        track.type == TRACK_TYPE_LOCAL -> DiscoverySource.LOCAL
        track.serviceId == 0 -> DiscoverySource.YOUTUBE
        track.serviceId == 1 -> DiscoverySource.SOUNDCLOUD
        track.serviceId == 4 -> DiscoverySource.BANDCAMP
        else -> null
    }

    private suspend fun safeLocal(seed: DiscoverySeed): List<TrackCandidate> =
        try {
            localProvider.fetchCandidates(seed)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            emptyList()
        }

    private suspend fun fetchExternal(
        seed: DiscoverySeed,
        forceRefresh: Boolean
    ): List<TrackCandidate> =
        supervisorScope {
            val jobs = listOf(
                async { safeProvider(30_000L) { extractorProvider.fetchCandidates(seed) } },
                async {
                    safeProvider(30_000L) {
                        freeProvider.fetchCandidates(seed, forceRefresh)
                    }
                },
                async {
                    safeProvider(45_000L) {
                        plannerProvider.fetchCandidates(seed, forceRefresh)
                    }
                }
            )
            val all = jobs.awaitAll().flatten()
            selectCandidates(all)
        }

    /**
     * Fresh rotates through the current song, other recently played artists and a couple of top
     * genres, so repeated pulls do not keep asking providers for the exact same seed.
     */
    private suspend fun buildRotationSeeds(primary: DiscoverySeed): List<DiscoverySeed> {
        val tracks = db.trackDao().getAll()
        if (tracks.isEmpty()) {
            return listOf(primary)
        }
        val stats = db.trackStatsDao().getAll().associateBy { it.trackId }
        val genresByTrack = db.genreDao().getAllGenreNames()
            .groupBy({ it.trackId }, { it.name })
        val out = ArrayList<DiscoverySeed>()
        out += primary
        val usedArtists = HashSet<String>()
        primary.artist?.let { usedArtists += MetadataNormalizer.normalizeName(it) }
        val recent = tracks.sortedWith(
            compareByDescending<TrackEntity> {
                stats[it.id]?.lastPlayedAt ?: it.lastPlayedAt
            }
                .thenByDescending {
                    (stats[it.id]?.playCount ?: it.playCount).coerceAtLeast(0)
                }
                .thenByDescending { it.addedAt }
        )
        for (track in recent) {
            if (out.size >= 1 + MAX_ROTATION_TRACK_SEEDS) {
                break
            }
            val artist = (track.primaryArtistName ?: track.artist).trim()
            val key = MetadataNormalizer.normalizeName(artist)
            if (key.isEmpty() || !usedArtists.add(key)) {
                continue
            }
            val source = sourceFor(track)
            out += DiscoverySeed(
                trackId = track.id,
                title = track.title.ifBlank { track.rawTitle }.trim().takeIf { it.isNotEmpty() },
                artist = artist.takeIf { it.isNotEmpty() },
                genres = genresByTrack[track.id].orEmpty().take(4),
                source = source,
                sourceUrl = track.remoteUrl?.takeIf {
                    source != null && source != DiscoverySource.LOCAL
                }
            )
        }
        val usedGenres = primary.genres.map { it.lowercase(Locale.ROOT) }.toSet()
        for (genre in topGenres(tracks, stats, genresByTrack)) {
            if (out.size >= 1 + MAX_ROTATION_TRACK_SEEDS + MAX_ROTATION_GENRE_SEEDS) {
                break
            }
            if (genre.lowercase(Locale.ROOT) in usedGenres) {
                continue
            }
            out += DiscoverySeed(genres = listOf(genre))
        }
        return out
    }

    private suspend fun safeProvider(
        timeoutMs: Long,
        block: suspend () -> List<TrackCandidate>
    ): List<TrackCandidate> = try {
        withTimeoutOrNull(timeoutMs) { withContext(Dispatchers.IO) { block() } } ?: emptyList()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        emptyList()
    }

    private fun selectCandidates(all: List<TrackCandidate>): List<TrackCandidate> {
        val valid = all.filter { it.source != DiscoverySource.LOCAL }
        val direct = valid.filter {
            it.source.serviceId != null && isUrl(it.queryOrUrl)
        }.distinctBy { it.queryOrUrl.lowercase(Locale.ROOT) }
        val queries = valid.filterNot {
            it.source.serviceId != null && isUrl(it.queryOrUrl)
        }.filter { it.queryOnly || it.title.isNotBlank() || it.queryOrUrl.isNotBlank() }
            .distinctBy { candidateKey(it) }
        return pickRoundRobin(direct, DIRECT_LIMIT) + pickRoundRobin(queries, QUERY_LIMIT)
    }

    private fun candidateKey(candidate: TrackCandidate): String = listOf(
        MetadataNormalizer.normalizeTitle(candidate.title),
        MetadataNormalizer.normalizeName(candidate.artist),
        DiscoveryVersionTags.extract(candidate.title).sorted().joinToString(",")
    ).joinToString("|")

    private fun pickRoundRobin(
        candidates: List<TrackCandidate>,
        limit: Int
    ): List<TrackCandidate> {
        val groups = candidates.groupBy { it.source }.values.toList()
        val out = ArrayList<TrackCandidate>(limit)
        var index = 0
        while (out.size < limit) {
            var added = false
            groups.forEach { group ->
                if (index < group.size && out.size < limit) {
                    out += group[index]
                    added = true
                }
            }
            if (!added) {
                break
            }
            index++
        }
        return out
    }

    private suspend fun safeResolve(candidates: List<TrackCandidate>): List<DiscoveryEntry> =
        try {
            resolver.resolve(candidates)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            emptyList()
        }

    private fun assemble(
        seed: DiscoverySeed,
        localCandidates: List<TrackCandidate>,
        freshEntries: List<DiscoveryEntry>,
        fromCache: Boolean
    ): DiscoveryFeed {
        val localEntries = localCandidates.mapNotNull(::toLocalEntry)
        val mixGroups = localEntries
            .filter { it.type == DiscoveryEntryType.DAILY_MIX && !it.mixTitle.isNullOrBlank() }
            .groupBy { it.mixTitle.orEmpty() }
        val mixes = mixGroups.map { (title, entries) ->
            DiscoveryMix(
                id = "mix:${title.lowercase(Locale.ROOT)}",
                title = title,
                subtitle = "${entries.size} songs",
                artworkUrl = entries.firstNotNullOfOrNull { it.artworkUrl },
                entries = entries
            )
        }.take(5)
        val because = (
            localEntries.filter { it.type == DiscoveryEntryType.BECAUSE_YOU_PLAYED } +
                localEntries.filter { it.type == DiscoveryEntryType.RADIO_SEED }
            ).distinctBy { it.localTrackId ?: it.id }.take(12)
        val seedLabel = seed.artist?.takeIf { it.isNotBlank() }
            ?: seed.title?.takeIf { it.isNotBlank() }
            ?: "your recent favorites"
        val freshDistinct = freshEntries.distinctBy { it.id }
        val fresh = (
            freshDistinct.filter { it.ownership != DiscoveryOwnership.OWNED } +
                freshDistinct.filter { it.ownership == DiscoveryOwnership.OWNED }
            ).take(14)
        return DiscoveryFeed(
            generatedAt = System.currentTimeMillis(),
            dailyMixes = mixes,
            becauseTitle = if (because.isEmpty()) null else "Because you played $seedLabel",
            because = because,
            fresh = fresh,
            fromCache = fromCache
        )
    }

    private fun toLocalEntry(candidate: TrackCandidate): DiscoveryEntry? {
        val localId = candidate.localTrackId ?: return null
        return DiscoveryEntry(
            id = "local:$localId",
            title = candidate.title,
            artist = candidate.artist,
            artworkUrl = candidate.artworkUrl,
            durationHintSec = candidate.durationHintSec,
            source = DiscoverySource.LOCAL,
            reasonLabel = candidate.reasonLabel,
            confidence = candidate.confidence,
            type = candidate.type,
            mixTitle = candidate.mixTitle,
            localTrackId = localId,
            existingTrackId = localId,
            ownership = DiscoveryOwnership.OWNED,
            queryOrUrl = candidate.queryOrUrl
        )
    }

    private fun isOnline(): Boolean = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java)
            ?: return@runCatching false
        val network = manager.activeNetwork ?: return@runCatching false
        val capabilities = manager.getNetworkCapabilities(network) ?: return@runCatching false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    private fun isUrl(value: String): Boolean =
        value.trim().startsWith("http://") || value.trim().startsWith("https://")

    private companion object {
        const val DIRECT_LIMIT = 8
        const val QUERY_LIMIT = 6
        const val STALE_AFTER_MS = 8L * 60L * 60L * 1000L
        const val MAX_ROTATION_TRACK_SEEDS = 4
        const val MAX_ROTATION_GENRE_SEEDS = 2
    }
}
