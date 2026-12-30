package org.schabi.newpipe.music.ui.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.BuildConfig
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.commands.ArtistCatalogProfile
import org.schabi.newpipe.music.data.MusicAccountService
import org.schabi.newpipe.music.data.db.DOWNLOAD_QUEUED
import org.schabi.newpipe.music.data.db.DOWNLOADING
import org.schabi.newpipe.music.data.db.PlaylistEntity
import org.schabi.newpipe.music.data.db.PlaylistWithCount
import org.schabi.newpipe.music.data.db.SearchHistoryEntity
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.ArtistDetail
import org.schabi.newpipe.music.data.library.ArtistSummary
import org.schabi.newpipe.music.data.library.GenreDetail
import org.schabi.newpipe.music.data.library.GenreSummary
import org.schabi.newpipe.music.discovery.DiscoveryEntry
import org.schabi.newpipe.music.discovery.DiscoveryFeed
import org.schabi.newpipe.music.discovery.DiscoveryMix
import org.schabi.newpipe.music.discovery.DiscoveryOwnership
import org.schabi.newpipe.music.discovery.DiscoverySong
import org.schabi.newpipe.music.linked.PlaylistLinks
import org.schabi.newpipe.music.local.ImportStatus
import org.schabi.newpipe.music.local.LocalImportWorker
import org.schabi.newpipe.music.playback.MusicPlayerController
import org.schabi.newpipe.music.playback.PlaybackQueue
import org.schabi.newpipe.music.stream.AudioDownloadWorker
import org.schabi.newpipe.music.stream.MusicService
import org.schabi.newpipe.music.stream.PartGroups
import org.schabi.newpipe.music.stream.PartsMergeWorker
import org.schabi.newpipe.music.stream.PlaylistPaging
import org.schabi.newpipe.music.stream.StreamParts
import org.schabi.newpipe.music.stream.VideoParts
import org.schabi.newpipe.music.update.AppVersion
import org.schabi.newpipe.music.update.ReleaseInfo
import org.schabi.newpipe.music.update.UpdateChecker
import org.schabi.newpipe.util.ExtractorHelper

data class SearchSong(
    val serviceId: Int,
    val url: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnailUrl: String?,
    /** For a part of a multi-part video: the video's title. */
    val album: String = ""
)

data class SearchUiState(
    val query: String = "",
    val serviceId: Int = 0,
    val songs: List<SearchSong> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val nextPage: Page? = null,
    val showLinkHint: Boolean = false,
    /** True once a search was submitted for the current query (enter/search pressed). */
    val searchSubmitted: Boolean = false
)

enum class SongListKind {
    /** The parts of one multi-part video. */
    PARTS,

    /** A playlist or album opened from a link. */
    PLAYLIST
}

/** Bottom sheet listing a group of songs that can be played or downloaded together. */
data class SongListUiState(
    val kind: SongListKind,
    val serviceId: Int,
    val url: String,
    val title: String,
    val songs: List<SearchSong> = emptyList(),
    val loading: Boolean = true,
    /** Later playlist pages are still being fetched. */
    val loadingMore: Boolean = false,
    /** The playlist is longer than [PlaylistPaging.MAX_SONGS]; only the first ones are listed. */
    val truncated: Boolean = false,
    /** Local playlist already linked to this remote playlist, if it was saved before. */
    val localPlaylistId: Long? = null,
    /** A save or refresh through [MusicGraph.linkedPlaylists] is in flight. */
    val savingPlaylist: Boolean = false,
    val error: String? = null
)

enum class UpdateCheckResult {
    AVAILABLE,
    UP_TO_DATE,
    FAILED
}

private const val UPDATE_TAG = "MusicUpdate"
private const val UPDATE_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L

/** Part counts looked up at once for search results; BiliBili throttles bursts. */
private const val PART_LOOKUPS = 3

enum class DownloadFeedback {
    STARTED,
    ALREADY_DOWNLOADED,
    IN_PROGRESS,
    NO_SOURCE
}

class MusicViewModel(application: Application) : AndroidViewModel(application) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appContext: Context =
        org.schabi.newpipe.music.data.MusicLocale.localized(application)
    private val repository = MusicGraph.repository
    private var searchJob: Job? = null
    private var songListJob: Job? = null
    private var linkRequestId = 0

    val tracks: StateFlow<List<TrackEntity>> = repository.allTracks
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val localTracks: StateFlow<List<TrackEntity>> = repository.localTracks
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val downloadedTracks: StateFlow<List<TrackEntity>> = repository.downloadedTracks
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val favorites: StateFlow<List<TrackEntity>> = repository.favoriteTracks
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentlyPlayed: StateFlow<List<TrackEntity>> = repository.recentlyPlayed
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentlyAdded: StateFlow<List<TrackEntity>> = repository.recentlyAdded
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val playlists: StateFlow<List<PlaylistWithCount>> = repository.playlists
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val localFolders = repository.localFolders
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val artists: StateFlow<List<ArtistSummary>> = MusicGraph.library.observeArtists()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val genres: StateFlow<List<GenreSummary>> = MusicGraph.library.observeGenres()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val genresByTrack: StateFlow<Map<Long, List<String>>> =
        MusicGraph.library.observeGenreNamesByTrack()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val pendingEnrichment: StateFlow<Int> =
        MusicGraph.database.trackDao().observeNeedsEnrichmentCount()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0)
    val discoveryFeed: StateFlow<DiscoveryFeed> = MusicGraph.discovery.feed
    val discoveryRefreshing: StateFlow<Boolean> = MusicGraph.discovery.refreshing
    val stats = repository.stats.stateIn(
        scope,
        SharingStarted.WhileSubscribed(5_000),
        org.schabi.newpipe.music.data.db.LibraryStats(0, 0, 0)
    )
    val recentSearches: StateFlow<List<SearchHistoryEntity>> = repository.recentSearches
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val importState = ImportStatus.state
    val accountState = MusicGraph.accounts.state

    val services: List<MusicService> = MusicGraph.search.services

    fun artistDetail(artistId: Long): Flow<ArtistDetail?> =
        MusicGraph.library.observeArtistDetail(artistId)

    suspend fun artistIdByName(name: String): Long? =
        MusicGraph.library.artistIdByName(name)

    suspend fun artistCatalogProfile(name: String): ArtistCatalogProfile? =
        MusicGraph.albumCatalog.artistProfile(name)

    fun genreDetail(genreId: Long): Flow<GenreDetail?> =
        MusicGraph.library.observeGenreDetail(genreId)

    fun trackGenreNames(trackId: Long): Flow<List<String>> =
        MusicGraph.library.observeTrackGenreNames(trackId)

    fun setTrackGenres(trackId: Long, names: List<String>) {
        scope.launch {
            runCatching { repository.setManualGenres(trackId, names) }
        }
    }

    init {
        // A killed process or a stopped worker can leave Track rows saying "Downloading 0%".
        // Check WorkManager's actual work on startup and turn only truly orphaned rows into
        // retryable failures.
        scope.launch {
            runCatching { AudioDownloadWorker.reconcileActiveDownloads(appContext) }
                .onFailure {
                    Log.w(
                        "MusicDownload",
                        "Download state reconciliation failed (${it.javaClass.simpleName})"
                    )
                }
        }
        scope.launch {
            runCatching { MusicGraph.discovery.ensureFresh() }
                .onFailure {
                    Log.w(
                        "MusicDiscovery",
                        "Initial discovery refresh failed (${it.javaClass.simpleName})"
                    )
                }
        }
    }

    fun refreshDiscovery() {
        scope.launch {
            runCatching {
                MusicGraph.discovery.refresh(
                    currentTrack = MusicPlayerController.state.value.current,
                    forceRefresh = true
                )
            }.onFailure {
                Log.w(
                    "MusicDiscovery",
                    "Discovery refresh failed (${it.javaClass.simpleName})"
                )
            }
        }
    }

    fun skipDiscoveryEntry(entryId: String) = MusicGraph.discovery.skipEntry(entryId)

    fun hideDiscoveryArtist(artist: String) = MusicGraph.discovery.hideArtist(artist)

    fun discoverySearchSong(entry: DiscoveryEntry): SearchSong? {
        val song = entry.resolvedSong ?: return null
        return SearchSong(
            serviceId = song.serviceId,
            url = song.url,
            title = song.title.ifBlank { entry.title },
            artist = song.artist.ifBlank { entry.artist },
            durationMs = song.durationMs,
            thumbnailUrl = song.thumbnailUrl ?: entry.artworkUrl
        )
    }

    fun playDiscoveryEntry(context: Context, entry: DiscoveryEntry) {
        scope.launch {
            try {
                val row = discoveryRowFor(entry)
                playDiscoveryQueue(context, row, entry.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("MusicDiscovery", "Discovery play failed (${error.javaClass.simpleName})")
            }
        }
    }

    fun playDiscoveryMix(context: Context, mix: DiscoveryMix) {
        scope.launch {
            try {
                playDiscoveryQueue(context, mix.entries, mix.entries.firstOrNull()?.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("MusicDiscovery", "Discovery mix play failed (${error.javaClass.simpleName})")
            }
        }
    }

    /**
     * Tapping a Discover card queues its visible row (Fresh for You or Because You Played) so
     * the next idea plays when the current song ends. Daily Mixes already queue their own entries.
     */
    private fun discoveryRowFor(entry: DiscoveryEntry): List<DiscoveryEntry> {
        val feed = MusicGraph.discovery.feed.value
        val row = when (entry.type) {
            org.schabi.newpipe.music.discovery.DiscoveryEntryType.FRESH -> feed.fresh
            org.schabi.newpipe.music.discovery.DiscoveryEntryType.BECAUSE_YOU_PLAYED,
            org.schabi.newpipe.music.discovery.DiscoveryEntryType.RADIO_SEED -> feed.because
            else -> feed.dailyMixes
                .firstOrNull { mix -> mix.entries.any { it.id == entry.id } }
                ?.entries
                ?: listOf(entry)
        }
        return if (row.any { it.id == entry.id }) row else listOf(entry)
    }

    private suspend fun playDiscoveryQueue(
        context: Context,
        entries: List<DiscoveryEntry>,
        startEntryId: String?
    ) {
        val tracks = ArrayList<TrackEntity>()
        var startTrackId: Long? = null
        entries.forEach { entry ->
            val track = discoveryEntryTrack(entry) ?: return@forEach
            if (entry.id == startEntryId) {
                startTrackId = track.id
            }
            if (tracks.none { it.id == track.id }) {
                tracks += track
            }
        }
        if (tracks.isEmpty()) {
            return
        }
        val index = startTrackId
            ?.let { id -> tracks.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
            ?: 0
        // A Discover row should play its next idea, not replay one song forever. A one-track row
        // also must not loop when the global repeat mode is All/One.
        val repeatMode = MusicPlayerController.state.value.repeatMode
        when {
            tracks.size <= 1 && repeatMode != PlaybackQueue.REPEAT_OFF ->
                MusicPlayerController.setRepeatMode(context, PlaybackQueue.REPEAT_OFF)
            repeatMode == PlaybackQueue.REPEAT_ONE ->
                MusicPlayerController.setRepeatMode(context, PlaybackQueue.REPEAT_ALL)
        }
        MusicPlayerController.playQueue(context, tracks, index)
        tracks.getOrNull(index)?.let { queueOtherParts(context, it) }
    }

    private suspend fun discoveryEntryTrack(entry: DiscoveryEntry): TrackEntity? {
        if (entry.ownership == DiscoveryOwnership.OWNED) {
            entry.existingTrackId?.let { id -> repository.getTrack(id)?.let { return it } }
            entry.localTrackId?.let { id -> repository.getTrack(id)?.let { return it } }
        }
        return discoverySearchSong(entry)?.let { ensurePlayableSong(it) }
    }

    private suspend fun ensurePlayableSong(song: SearchSong): TrackEntity =
        repository.ensureStreamTrack(
            serviceId = song.serviceId,
            url = song.url,
            title = song.title,
            artist = song.artist,
            durationMs = song.durationMs,
            thumbnailUrl = song.thumbnailUrl
        )

    private val _search = MutableStateFlow(
        SearchUiState(
            serviceId = MusicGraph.preferences.preferredService.value
        )
    )
    val search: StateFlow<SearchUiState> = _search.asStateFlow()

    private val _songList = MutableStateFlow<SongListUiState?>(null)
    val songList: StateFlow<SongListUiState?> = _songList.asStateFlow()

    private val _partCounts = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Number of parts of each video looked up so far, keyed by [PartGroups.key]. */
    val partCounts: StateFlow<Map<String, Int>> = _partCounts.asStateFlow()

    private fun rememberPartCount(serviceId: Int, url: String, count: Int) {
        _partCounts.update { it + (PartGroups.key(serviceId, url) to count.coerceAtLeast(1)) }
    }

    private val partLookups = HashSet<String>()

    /** Finds out which of [songs] are multi-part videos, a few at a time. */
    private fun lookUpPartCounts(songs: List<SearchSong>) {
        val pending = songs.filter { song ->
            val key = PartGroups.key(song.serviceId, song.url)
            supportsParts(song.serviceId) && key !in _partCounts.value && partLookups.add(key)
        }
        if (pending.isEmpty()) {
            return
        }
        scope.launch {
            val gate = Semaphore(PART_LOOKUPS)
            pending.map { song ->
                async {
                    gate.withPermit {
                        val count = MusicGraph.search.partCount(song.serviceId, song.url)
                        if (count != null) {
                            rememberPartCount(song.serviceId, song.url, count)
                        } else {
                            // Retried with the next search that lists it.
                            partLookups.remove(PartGroups.key(song.serviceId, song.url))
                        }
                    }
                }
            }.awaitAll()
        }
    }

    fun onQueryChange(query: String) {
        if (query.isBlank()) {
            // Clearing the box returns to the recent-search view instead of leaving stale
            // results behind. This also cancels an in-flight normal or link search.
            searchJob?.cancel()
            linkRequestId += 1
            _search.update {
                it.copy(
                    query = query,
                    songs = emptyList(),
                    nextPage = null,
                    loading = false,
                    loadingMore = false,
                    searchSubmitted = false,
                    error = null
                )
            }
            return
        }
        // Typing alone must not be treated as a submitted search, otherwise the result list
        // would flash "no results" before the user presses enter.
        _search.update {
            it.copy(query = query, searchSubmitted = false, error = null)
        }
    }

    fun selectService(serviceId: Int) {
        if (serviceId == _search.value.serviceId) {
            return
        }
        MusicGraph.preferences.setPreferredService(serviceId)
        _search.update {
            it.copy(
                serviceId = serviceId,
                songs = emptyList(),
                nextPage = null,
                error = null,
                searchSubmitted = false
            )
        }
        if (_search.value.query.isNotBlank()) {
            search()
        }
    }

    fun search() {
        val state = _search.value
        if (state.query.isBlank()) {
            return
        }
        linkRequestId += 1
        searchJob?.cancel()
        _search.update {
            it.copy(
                loading = true,
                error = null,
                songs = emptyList(),
                nextPage = null,
                searchSubmitted = true
            )
        }
        val requestQuery = state.query
        val requestService = state.serviceId
        searchJob = scope.launch {
            try {
                val page = MusicGraph.search.search(requestService, requestQuery)
                _search.update {
                    if (it.query == requestQuery && it.serviceId == requestService) {
                        it.copy(
                            loading = false,
                            songs = page.items.map { item ->
                                item.toSearchSong(requestService)
                            },
                            nextPage = page.nextPage
                        )
                    } else {
                        it
                    }
                }
                if (_search.value.query == requestQuery &&
                    _search.value.serviceId == requestService
                ) {
                    lookUpPartCounts(_search.value.songs)
                    repository.recordSearch(requestQuery, requestService)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("MusicSearch", "Search failed for $requestService", error)
                _search.update {
                    if (it.query == requestQuery && it.serviceId == requestService) {
                        it.copy(loading = false, error = friendlyMessage(error))
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun searchFor(query: String) {
        _search.update { it.copy(query = query) }
        search()
    }

    fun ensureSearchTrack(song: SearchSong, onReady: (TrackEntity) -> Unit) {
        scope.launch {
            val track = repository.ensureStreamTrack(
                serviceId = song.serviceId,
                url = song.url,
                title = song.title,
                artist = song.artist,
                durationMs = song.durationMs,
                thumbnailUrl = song.thumbnailUrl
            )
            onReady(track)
        }
    }

    fun loadMore() {
        val state = _search.value
        val page = state.nextPage ?: return
        if (state.loading || state.loadingMore) {
            return
        }
        _search.update { it.copy(loadingMore = true, error = null) }
        val requestQuery = state.query
        val requestService = state.serviceId
        scope.launch {
            try {
                val result = MusicGraph.search.search(requestService, requestQuery, page)
                _search.update {
                    if (it.query == requestQuery && it.serviceId == requestService) {
                        it.copy(
                            loadingMore = false,
                            songs = it.songs + result.items.map { item ->
                                item.toSearchSong(requestService)
                            },
                            nextPage = result.nextPage
                        )
                    } else {
                        it
                    }
                }
                lookUpPartCounts(_search.value.songs)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _search.update {
                    if (it.query == requestQuery && it.serviceId == requestService) {
                        it.copy(loadingMore = false, error = friendlyMessage(error))
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun openLink(context: Context, url: String) {
        if (url.isBlank()) {
            return
        }
        val normalizedUrl = PlaylistLinks.normalizeLink(url)
        searchJob?.cancel()
        val requestId = ++linkRequestId
        _search.update { it.copy(loading = true, error = null, showLinkHint = false, searchSubmitted = false) }
        searchJob = scope.launch {
            try {
                val serviceId = MusicGraph.search.serviceIdForUrl(normalizedUrl)
                if (requestId != linkRequestId) {
                    return@launch
                }
                if (serviceId == null) {
                    _search.update {
                        it.copy(
                            loading = false,
                            error = appContext.getString(R.string.pm_error_unrecognized_link)
                        )
                    }
                    return@launch
                }
                val linkType = MusicGraph.search.linkType(serviceId, normalizedUrl)
                if (requestId != linkRequestId) {
                    return@launch
                }
                when (linkType) {
                    StreamingService.LinkType.PLAYLIST -> {
                        _search.update { it.copy(loading = false) }
                        openPlaylist(
                            serviceId,
                            PlaylistLinks.canonicalUrl(serviceId, normalizedUrl)
                        )
                        return@launch
                    }

                    StreamingService.LinkType.CHANNEL -> {
                        _search.update {
                            it.copy(
                                loading = false,
                                error = appContext.getString(R.string.pm_error_channel_link)
                            )
                        }
                        return@launch
                    }

                    else -> Unit
                }
                if (requestId != linkRequestId) {
                    return@launch
                }
                val info = withContext(Dispatchers.IO) {
                    ExtractorHelper.getNewStreamInfo(serviceId, normalizedUrl)
                }
                if (requestId != linkRequestId) {
                    return@launch
                }
                val track = repository.ensureStreamTrack(
                    serviceId = serviceId,
                    url = normalizedUrl,
                    title = info.name.orEmpty()
                        .ifBlank { appContext.getString(R.string.pm_untitled_song) },
                    artist = info.uploaderName.orEmpty(),
                    durationMs = if (info.duration > 0) info.duration * 1000 else 0,
                    thumbnailUrl = info.thumbnailUrl
                )
                _search.update {
                    it.copy(
                        loading = false,
                        serviceId = serviceId,
                        query = info.name.orEmpty(),
                        songs = emptyList(),
                        nextPage = null
                    )
                }
                MusicPlayerController.playSingle(context, track)
                val partitions = info.partitions.orEmpty()
                queueOtherParts(
                    context,
                    track,
                    VideoParts(
                        StreamParts.videoTitle(info.name.orEmpty(), partitions.map { it.name }),
                        partitions
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (requestId == linkRequestId) {
                    _search.update {
                        it.copy(loading = false, error = friendlyMessage(error))
                    }
                }
            }
        }
    }

    fun playSearchSong(context: Context, song: SearchSong) {
        scope.launch {
            val track = repository.ensureStreamTrack(
                serviceId = song.serviceId,
                url = song.url,
                title = song.title,
                artist = song.artist,
                durationMs = song.durationMs,
                thumbnailUrl = song.thumbnailUrl
            )
            MusicPlayerController.playSingle(context, track)
            queueOtherParts(context, track)
        }
    }

    fun downloadSearchSong(
        context: Context,
        song: SearchSong,
        onFeedback: ((DownloadFeedback) -> Unit)? = null,
        treeUri: String? = null
    ) {
        scope.launch {
            val track = repository.ensureStreamTrack(
                serviceId = song.serviceId,
                url = song.url,
                title = song.title,
                artist = song.artist,
                durationMs = song.durationMs,
                thumbnailUrl = song.thumbnailUrl
            )
            startDownload(context, track, onFeedback, treeUri = treeUri)
        }
    }

    fun supportsParts(serviceId: Int): Boolean = MusicGraph.search.supportsParts(serviceId)

    fun openParts(serviceId: Int, url: String, title: String) {
        songListJob?.cancel()
        _songList.value = SongListUiState(
            kind = SongListKind.PARTS,
            serviceId = serviceId,
            url = url,
            title = title
        )
        songListJob = scope.launch {
            try {
                val parts = MusicGraph.search.loadParts(serviceId, url)
                rememberPartCount(serviceId, url, parts.items.size)
                val songs = parts.items.toPartSongs(serviceId, parts.title)
                _songList.update {
                    it?.copy(
                        loading = false,
                        songs = songs,
                        title = parts.title.ifBlank { it.title }
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(
                    "MusicSearch",
                    "Loading parts failed for $serviceId: ${error.javaClass.simpleName}"
                )
                _songList.update {
                    it?.copy(
                        loading = false,
                        error = appContext.getString(R.string.pm_error_parts_failed)
                    )
                }
            }
        }
    }

    /**
     * Lists a playlist or album. The first page shows at once; the remaining pages keep loading
     * in the background so that "play all" and "download all" cover the whole list.
     */
    fun openPlaylist(serviceId: Int, url: String) {
        songListJob?.cancel()
        _songList.value = SongListUiState(
            kind = SongListKind.PLAYLIST,
            serviceId = serviceId,
            url = url,
            title = url
        )
        songListJob = scope.launch {
            try {
                val remoteKey = PlaylistLinks.canonicalKey(serviceId, url)
                val linked = withContext(Dispatchers.IO) {
                    repository.findLinkedPlaylist(remoteKey)
                }
                _songList.update { current ->
                    if (current != null &&
                        current.serviceId == serviceId &&
                        current.url == url
                    ) {
                        current.copy(localPlaylistId = linked?.id)
                    } else {
                        current
                    }
                }
                val first = MusicGraph.search.loadPlaylist(serviceId, url)
                var songs = PlaylistPaging.append(
                    emptyList(),
                    first.items.map { it.toPlaylistSong(serviceId, first.uploaderName) }
                ) { it.url }
                var next = first.nextPage
                _songList.update {
                    it?.copy(
                        title = first.name.ifBlank { it.title },
                        songs = songs,
                        loading = false,
                        loadingMore = PlaylistPaging.hasMore(songs.size, next != null)
                    )
                }
                while (next != null && PlaylistPaging.hasMore(songs.size, true)) {
                    val page = MusicGraph.search.loadMorePlaylist(serviceId, url, next)
                    songs = PlaylistPaging.append(
                        songs,
                        page.items.map { it.toPlaylistSong(serviceId, first.uploaderName) }
                    ) { it.url }
                    next = page.nextPage
                    _songList.update { it?.copy(songs = songs) }
                }
                _songList.update { it?.copy(loadingMore = false, truncated = next != null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(
                    "MusicSearch",
                    "Loading playlist failed for $serviceId: ${error.javaClass.simpleName}"
                )
                _songList.update {
                    // Keep what was already listed when only a later page failed.
                    it?.copy(
                        loading = false,
                        loadingMore = false,
                        error = if (it.songs.isEmpty()) {
                            appContext.getString(R.string.pm_error_playlist_failed)
                        } else {
                            null
                        }
                    )
                }
            }
        }
    }

    fun closeSongList() {
        songListJob?.cancel()
        _songList.value = null
    }

    /**
     * Saves the playlist shown in the link sheet as a local linked playlist (named after the
     * remote playlist) or refreshes it when it is already linked. The sheet stays open and its
     * action changes to "Sync playlist now"; the Playlists tab shows the local copy immediately.
     */
    fun saveOrSyncSongListPlaylist(onResult: (String) -> Unit) {
        val state = _songList.value ?: return
        if (state.kind != SongListKind.PLAYLIST || state.savingPlaylist) {
            return
        }
        val serviceId = state.serviceId
        val url = state.url
        _songList.update { current ->
            if (current != null && current.serviceId == serviceId && current.url == url) {
                current.copy(savingPlaylist = true)
            } else {
                current
            }
        }
        scope.launch {
            try {
                val result = MusicGraph.linkedPlaylists.importOrSync(serviceId, url)
                _songList.update { current ->
                    if (current != null &&
                        current.serviceId == serviceId &&
                        current.url == url
                    ) {
                        current.copy(
                            savingPlaylist = false,
                            localPlaylistId = result.playlistId
                        )
                    } else {
                        current
                    }
                }
                onResult(
                    appContext.getString(
                        if (result.created) {
                            R.string.pm_linked_playlist_saved
                        } else {
                            R.string.pm_linked_playlist_synced
                        },
                        result.name,
                        result.trackCount
                    )
                )
            } catch (cancelled: CancellationException) {
                _songList.update { current ->
                    if (current != null && current.serviceId == serviceId && current.url == url) {
                        current.copy(savingPlaylist = false)
                    } else {
                        current
                    }
                }
                throw cancelled
            } catch (error: Exception) {
                _songList.update { current ->
                    if (current != null && current.serviceId == serviceId && current.url == url) {
                        current.copy(savingPlaylist = false)
                    } else {
                        current
                    }
                }
                Log.w(
                    "MusicSearch",
                    "Linked playlist save failed for $serviceId (${error.javaClass.simpleName})"
                )
                onResult(friendlyMessage(error))
            }
        }
    }

    /** Manual "Sync now" for a local playlist linked to a remote playlist. */
    fun syncLinkedPlaylist(playlistId: Long, onResult: (String) -> Unit) {
        scope.launch {
            try {
                val result = MusicGraph.linkedPlaylists.syncById(playlistId)
                if (result == null) {
                    onResult(appContext.getString(R.string.pm_linked_playlist_not_linked))
                } else {
                    onResult(
                        appContext.getString(
                            R.string.pm_linked_playlist_synced,
                            result.name,
                            result.trackCount
                        )
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(
                    "MusicSearch",
                    "Linked playlist $playlistId sync failed (${error.javaClass.simpleName})"
                )
                onResult(friendlyMessage(error))
            }
        }
    }

    /** The listed songs at [indices], in list order. */
    private fun songListPick(indices: List<Int>): List<SearchSong> {
        val songs = _songList.value?.songs.orEmpty()
        return indices.distinct().sorted().mapNotNull { songs.getOrNull(it) }
    }

    /** Plays the songs at [indices], starting with the one at [startIndex] among them. */
    fun playSongList(context: Context, indices: List<Int>, startIndex: Int) {
        val songs = songListPick(indices)
        if (songs.isEmpty()) {
            return
        }
        scope.launch {
            MusicPlayerController.playQueue(context, ensurePartTracks(songs), startIndex)
        }
    }

    /**
     * Queues every picked song that is neither downloaded nor already in the download list.
     * A linked playlist's title is passed as the playlist context so `{playlist}` templates and
     * per-playlist-name rules work; [treeUri] is the batch folder picked once by the UI.
     */
    fun downloadSongList(
        context: Context,
        indices: List<Int>,
        onQueued: (Int) -> Unit,
        treeUri: String? = null
    ) {
        val songs = songListPick(indices)
        if (songs.isEmpty()) {
            return
        }
        val listing = _songList.value
        val playlistName = listing?.title?.takeIf {
            listing.kind == SongListKind.PLAYLIST && it.isNotBlank()
        }
        val localPlaylistId = listing?.localPlaylistId
        scope.launch {
            val pending = ensurePartTracks(songs).filter { track ->
                track.remoteUrl != null &&
                    !repository.hasLocalSource(track) &&
                    track.downloadState != DOWNLOADING &&
                    track.downloadState != DOWNLOAD_QUEUED
            }
            pending.forEach { track ->
                repository.setDownloadState(track.id, DOWNLOAD_QUEUED, 0, null)
            }
            AudioDownloadWorker.enqueueBatch(
                context = context,
                trackIds = pending.map { it.id },
                treeUri = treeUri,
                playlistId = localPlaylistId,
                playlistName = playlistName
            )
            onQueued(pending.size)
        }
    }

    /**
     * Queues the remote songs of a user playlist as one batch. Every worker gets the same
     * playlist context (id + name) and the same optional SAF batch folder, so the configured
     * playlist rule, channel rule or audio template resolves consistently for the batch.
     */
    fun downloadPlaylistTracks(
        context: Context,
        tracks: List<TrackEntity>,
        playlistId: Long?,
        playlistName: String?,
        treeUri: String? = null,
        onQueued: (Int) -> Unit
    ) {
        scope.launch {
            val pending = tracks.filter { track ->
                track.remoteUrl != null &&
                    !repository.hasLocalSource(track) &&
                    track.downloadState != DOWNLOADING &&
                    track.downloadState != DOWNLOAD_QUEUED
            }
            pending.forEach { track ->
                repository.setDownloadState(track.id, DOWNLOAD_QUEUED, 0, null)
            }
            AudioDownloadWorker.enqueueBatch(
                context = context,
                trackIds = pending.map { it.id },
                treeUri = treeUri,
                playlistId = playlistId,
                playlistName = playlistName
            )
            onQueued(pending.size)
        }
    }

    /**
     * Deletes the downloaded audio of the picked songs and cancels their running downloads. The
     * songs stay in playlists and can be downloaded again.
     */
    fun deleteSongListDownloads(context: Context, indices: List<Int>, onDeleted: (Int) -> Unit) {
        val songs = songListPick(indices)
        if (songs.isEmpty()) {
            return
        }
        scope.launch {
            val owned = songs.mapNotNull { repository.findStreamTrack(it.serviceId, it.url) }
                .filter { track ->
                    repository.hasLocalSource(track) ||
                        track.downloadState == DOWNLOADING ||
                        track.downloadState == DOWNLOAD_QUEUED
                }
            owned.forEach { AudioDownloadWorker.cancel(context, it.id) }
            repository.clearDownloads(owned.map { it.id })
            onDeleted(owned.size)
        }
    }

    /** Joins the picked parts, in order, into one song named [title] in the library. */
    fun mergeSongList(
        context: Context,
        indices: List<Int>,
        title: String,
        deleteParts: Boolean,
        onQueued: () -> Unit
    ) {
        val songs = songListPick(indices)
        if (songs.size < 2 || title.isBlank()) {
            return
        }
        scope.launch {
            val ids = ensurePartTracks(songs).map { it.id }
            PartsMergeWorker.enqueue(context, ids, title.trim(), deleteParts)
            onQueued()
        }
    }

    fun ensureSongListTracks(indices: List<Int>, onReady: (List<TrackEntity>) -> Unit) {
        val songs = songListPick(indices)
        if (songs.isEmpty()) {
            return
        }
        scope.launch { onReady(ensurePartTracks(songs)) }
    }

    private suspend fun ensurePartTracks(songs: List<SearchSong>): List<TrackEntity> =
        songs.map { song -> ensurePartTrack(song) }

    private suspend fun ensurePartTrack(song: SearchSong): TrackEntity =
        repository.ensureStreamTrack(
            serviceId = song.serviceId,
            url = song.url,
            title = song.title,
            artist = song.artist,
            durationMs = song.durationMs,
            thumbnailUrl = song.thumbnailUrl,
            album = song.album
        )

    /**
     * Playing one part of a multi-part video keeps going with the next parts: once they are
     * known they are queued around [track] without interrupting it. [known] skips the lookup
     * when the caller already extracted the parts.
     */
    private fun queueOtherParts(
        context: Context,
        track: TrackEntity,
        known: VideoParts? = null
    ) {
        val url = track.remoteUrl ?: return
        if (!supportsParts(track.serviceId)) {
            return
        }
        scope.launch {
            val parts = try {
                known?.takeIf { it.items.size > 1 }
                    ?: MusicGraph.search.loadParts(track.serviceId, url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(
                    "MusicSearch",
                    "Loading parts failed for track ${track.id}: ${error.javaClass.simpleName}"
                )
                return@launch
            }
            rememberPartCount(track.serviceId, url, parts.items.size)
            val songs = parts.items.toPartSongs(track.serviceId, parts.title)
            val anchor = StreamParts.indexOf(songs.map { it.url }, url)
            if (songs.size < 2 || anchor < 0) {
                return@launch
            }
            // The playing song keeps its own row, even when it was opened from another URL form;
            // it takes its part's name and keeps the video's title as its album.
            val anchorTrack = repository.ensureStreamTrack(
                serviceId = track.serviceId,
                url = url,
                title = songs[anchor].title,
                artist = track.artist,
                durationMs = track.durationMs,
                thumbnailUrl = track.thumbnailUrl,
                album = parts.title
            )
            val partTracks = songs.mapIndexed { index, song ->
                if (index == anchor) anchorTrack else ensurePartTrack(song)
            }
            MusicPlayerController.expandCurrent(context, track, partTracks)
        }
    }

    /** Album tracks often leave the uploader blank; the album's own uploader fills in. */
    private fun StreamInfoItem.toPlaylistSong(serviceId: Int, listUploader: String): SearchSong {
        val song = toSearchSong(serviceId)
        return if (song.artist.isBlank()) song.copy(artist = listUploader) else song
    }

    private fun List<StreamInfoItem>.toPartSongs(
        serviceId: Int,
        videoTitle: String
    ): List<SearchSong> =
        mapIndexed { index, item ->
            val number = StreamParts.partNumber(item.url) ?: (index + 1)
            item.toSearchSong(serviceId).copy(
                title = StreamParts.title(item.name, number),
                album = videoTitle
            )
        }

    fun playTracks(context: Context, tracks: List<TrackEntity>, startIndex: Int = 0) {
        MusicPlayerController.playQueue(context, tracks, startIndex)
    }

    fun shuffleTracks(context: Context, tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) {
            return
        }
        MusicPlayerController.playQueue(context, tracks, tracks.indices.random())
        // Shuffle is a toggle; only switch it on when it is not on already.
        if (!MusicPlayerController.state.value.shuffle) {
            MusicPlayerController.toggleShuffle(context)
        }
    }

    fun playFavorites(context: Context, shuffle: Boolean = false) {
        val songs = favorites.value
        if (songs.isEmpty()) {
            return
        }
        MusicPlayerController.playQueue(context, songs, 0)
        if (shuffle) {
            MusicPlayerController.toggleShuffle(context)
        }
    }

    fun toggleFavorite(track: TrackEntity) {
        scope.launch {
            repository.setFavorite(track.id, !track.isFavorite)
        }
    }

    /**
     * Batch favorite/unfavorite. When every track is already a favorite the selection is
     * unfavorited instead, so the action works as a toggle for the whole selection.
     */
    fun toggleFavorites(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) {
            return
        }
        val favorite = !tracks.all { it.isFavorite }
        scope.launch {
            repository.setFavorites(tracks.map { it.id }, favorite)
        }
    }

    fun startDownload(
        context: Context,
        track: TrackEntity,
        onFeedback: ((DownloadFeedback) -> Unit)? = null,
        treeUri: String? = null
    ) {
        if (track.remoteUrl == null) {
            onFeedback?.invoke(DownloadFeedback.NO_SOURCE)
            return
        }
        if (repository.hasLocalSource(track)) {
            onFeedback?.invoke(DownloadFeedback.ALREADY_DOWNLOADED)
            return
        }
        if (track.downloadState == DOWNLOADING || track.downloadState == DOWNLOAD_QUEUED) {
            onFeedback?.invoke(DownloadFeedback.IN_PROGRESS)
            return
        }
        scope.launch {
            repository.setDownloadState(track.id, DOWNLOAD_QUEUED, 0, null)
            AudioDownloadWorker.enqueue(context, track.id, treeUri = treeUri)
            onFeedback?.invoke(DownloadFeedback.STARTED)
        }
    }

    fun cancelDownload(context: Context, track: TrackEntity) {
        scope.launch {
            AudioDownloadWorker.cancel(context, track.id)
            repository.setDownloadState(track.id, 0, 0, null)
        }
    }

    /** Clears failure states without deleting the songs; they stay in the library and playlists. */
    fun clearFailedDownloads(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) {
            return
        }
        scope.launch {
            repository.clearFailedDownloads(tracks.map { it.id })
        }
    }

    fun saveLogin(
        service: MusicAccountService,
        cookies: String?,
        poToken: String? = null
    ): Boolean = MusicGraph.accounts.saveLogin(service, cookies, poToken)

    fun logout(service: MusicAccountService) {
        MusicGraph.accounts.logout(service)
    }

    fun deleteTracks(tracks: List<TrackEntity>) {
        scope.launch {
            repository.deleteTracks(tracks)
        }
    }

    fun createPlaylist(name: String, onCreated: ((Long) -> Unit)? = null) {
        scope.launch {
            val id = repository.createPlaylist(name)
            onCreated?.invoke(id)
        }
    }

    fun renamePlaylist(id: Long, name: String) {
        scope.launch { repository.renamePlaylist(id, name) }
    }

    fun deletePlaylist(id: Long) {
        scope.launch { repository.deletePlaylist(id) }
    }

    fun addToPlaylist(playlistId: Long, trackIds: List<Long>) {
        if (trackIds.isEmpty()) {
            return
        }
        scope.launch { repository.addAllToPlaylist(playlistId, trackIds) }
    }

    fun removeFromPlaylist(playlistId: Long, trackId: Long) {
        scope.launch { repository.removeFromPlaylist(playlistId, trackId) }
    }

    fun movePlaylistTrack(playlistId: Long, trackId: Long, offset: Int) {
        scope.launch { repository.movePlaylistTrack(playlistId, trackId, offset) }
    }

    /** Indexes a SAF folder in place. Called for a newly picked folder and for rescans. */
    fun scanFolder(context: Context, treeUri: String) {
        ImportStatus.begin()
        val request = OneTimeWorkRequestBuilder<LocalImportWorker>()
            .setInputData(workDataOf(LocalImportWorker.KEY_TREE_URI to treeUri))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            LocalImportWorker.UNIQUE_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    /** Indexes one audio document in place. */
    fun scanFile(context: Context, documentUri: String) {
        ImportStatus.begin()
        val request = OneTimeWorkRequestBuilder<LocalImportWorker>()
            .setInputData(workDataOf(LocalImportWorker.KEY_DOCUMENT_URI to documentUri))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            LocalImportWorker.UNIQUE_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelImport(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(LocalImportWorker.UNIQUE_NAME)
        ImportStatus.finish(appContext.getString(R.string.pm_import_cancelled))
    }

    fun clearImportStatus() {
        ImportStatus.clear()
    }

    fun serviceLabel(serviceId: Int): String =
        services.firstOrNull { it.id == serviceId }?.shortName
            ?: MusicGraph.search.serviceName(serviceId)

    fun playlist(id: Long): Flow<PlaylistEntity?> = repository.playlist(id)

    fun playlistTracks(id: Long): Flow<List<TrackEntity>> = repository.playlistTracks(id)

    fun track(id: Long): Flow<TrackEntity?> = repository.track(id)

    fun deleteSearchHistory(query: String, serviceId: Int) {
        scope.launch { repository.deleteSearchHistory(query, serviceId) }
    }

    fun clearSearchHistory() {
        scope.launch { repository.clearSearchHistory() }
    }

    fun clearPlayHistory() {
        scope.launch { repository.clearPlayHistory() }
    }

    private fun StreamInfoItem.toSearchSong(serviceId: Int): SearchSong = SearchSong(
        serviceId = serviceId,
        url = url,
        title = name.orEmpty().ifBlank { appContext.getString(R.string.pm_untitled_song) },
        artist = uploaderName.orEmpty(),
        durationMs = if (duration > 0) duration * 1000 else 0,
        thumbnailUrl = thumbnailUrl
    )

    private fun friendlyMessage(error: Throwable): String {
        val text = error.message.orEmpty()
        return when {
            error is org.schabi.newpipe.extractor.exceptions.AntiBotException ||
                text.contains("not a bot", true) ->
                appContext.getString(R.string.pm_error_antibot)
            error is org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException ->
                appContext.getString(R.string.pm_error_unavailable)
            text.contains("Bilibili", true) ->
                appContext.getString(R.string.pm_error_bilibili)
            text.contains("Unable to resolve host", true) ||
                text.contains("timeout", true) ||
                text.contains("network", true) ||
                error is java.net.UnknownHostException ->
                appContext.getString(R.string.pm_error_network)
            text.contains("ReCaptcha", true) ->
                appContext.getString(R.string.pm_error_recaptcha)
            text.isNotBlank() -> text
            else -> appContext.getString(R.string.pm_error_search_failed)
        }
    }

    // region updates

    private val _availableUpdate = MutableStateFlow<ReleaseInfo?>(null)
    /** Newer GitHub release waiting for the user's decision, shown as a dialog. */
    val availableUpdate: StateFlow<ReleaseInfo?> = _availableUpdate.asStateFlow()

    private val _checkingUpdate = MutableStateFlow(false)
    val checkingUpdate: StateFlow<Boolean> = _checkingUpdate.asStateFlow()

    init {
        val prefs = MusicGraph.preferences
        if (prefs.autoUpdateCheck.value &&
            System.currentTimeMillis() - prefs.lastUpdateCheck > UPDATE_CHECK_INTERVAL_MS
        ) {
            checkForUpdates(manual = false)
        }
    }

    /**
     * Looks up the latest GitHub release. Automatic checks are silent on failure and skip the
     * version the user dismissed; manual checks always report through [onResult].
     */
    fun checkForUpdates(manual: Boolean, onResult: (UpdateCheckResult) -> Unit = {}) {
        if (_checkingUpdate.value) {
            return
        }
        _checkingUpdate.value = true
        scope.launch {
            val outcome = try {
                val release = UpdateChecker.latestRelease()
                MusicGraph.preferences.lastUpdateCheck = System.currentTimeMillis()
                val skipped = !manual &&
                    release.version == MusicGraph.preferences.skippedUpdateVersion
                if (AppVersion.isNewer(release.version, BuildConfig.VERSION_NAME) && !skipped) {
                    _availableUpdate.value = release
                    UpdateCheckResult.AVAILABLE
                } else {
                    UpdateCheckResult.UP_TO_DATE
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(UPDATE_TAG, "Update check failed: ${error.javaClass.simpleName}")
                UpdateCheckResult.FAILED
            } finally {
                _checkingUpdate.value = false
            }
            if (manual) {
                onResult(outcome)
            }
        }
    }

    fun dismissUpdate(skipVersion: Boolean) {
        val release = _availableUpdate.value ?: return
        if (skipVersion) {
            MusicGraph.preferences.skippedUpdateVersion = release.version
        }
        _availableUpdate.value = null
    }

    // endregion

    override fun onCleared() {
        searchJob?.cancel()
        songListJob?.cancel()
        scope.cancel()
        super.onCleared()
    }
}
