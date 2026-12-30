package org.schabi.newpipe.music.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.schabi.newpipe.R
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.data.MusicAccountService
import org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
import org.schabi.newpipe.music.data.db.DOWNLOAD_NONE
import org.schabi.newpipe.music.data.db.DOWNLOAD_QUEUED
import org.schabi.newpipe.music.data.db.DOWNLOADING
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.commands.ArtistCatalogProfile
import org.schabi.newpipe.music.commands.CommandLibraryFilter
import org.schabi.newpipe.music.discovery.DiscoveryOwnership
import org.schabi.newpipe.music.download.DownloadRuleKeys
import org.schabi.newpipe.music.enrichment.DeepSeekKeyCheckResult
import org.schabi.newpipe.music.enrichment.DeepSeekKeyValidator
import org.schabi.newpipe.music.enrichment.DeepSeekTagWorker
import org.schabi.newpipe.music.playback.MusicPlayerController
import org.schabi.newpipe.music.playback.PlaybackQueue
import org.schabi.newpipe.music.stream.PartGroups
import org.schabi.newpipe.music.ui.components.AddSongsSheet
import org.schabi.newpipe.music.ui.components.AddToPlaylistSheet
import org.schabi.newpipe.music.ui.components.AuroraBackground
import org.schabi.newpipe.music.ui.components.CommandSheet
import org.schabi.newpipe.music.ui.components.DownloadsSheet
import org.schabi.newpipe.music.ui.components.FullPlayer
import org.schabi.newpipe.music.ui.components.GenreEditDialog
import org.schabi.newpipe.music.ui.components.MiniPlayer
import org.schabi.newpipe.music.ui.components.MusicBottomBar
import org.schabi.newpipe.music.ui.components.SongListSheet
import org.schabi.newpipe.music.ui.components.QueueSheet
import org.schabi.newpipe.music.ui.components.SleepTimerSheet
import org.schabi.newpipe.music.ui.components.UpdateDialog
import org.schabi.newpipe.music.ui.components.TrackActionsSheet
import org.schabi.newpipe.music.ui.screens.AlbumDetailScreen
import org.schabi.newpipe.music.ui.screens.AlbumPageSource
import org.schabi.newpipe.music.ui.screens.ArtistDetailScreen
import org.schabi.newpipe.music.ui.screens.DownloadSettingsScreen
import org.schabi.newpipe.music.ui.screens.FavoritesScreen
import org.schabi.newpipe.music.ui.screens.GenreDetailScreen
import org.schabi.newpipe.music.ui.screens.HomeScreen
import org.schabi.newpipe.music.ui.screens.LibraryFilter
import org.schabi.newpipe.music.ui.screens.LibraryScreen
import org.schabi.newpipe.music.ui.screens.MetadataEnrichmentScreen
import org.schabi.newpipe.music.ui.screens.OnlineArtistScreen
import org.schabi.newpipe.music.ui.screens.PlaylistDetailScreen
import org.schabi.newpipe.music.ui.screens.PlaylistsScreen
import org.schabi.newpipe.music.ui.screens.ProfileScreen
import org.schabi.newpipe.music.ui.screens.SearchScreen
import org.schabi.newpipe.music.ui.theme.ColorSchemeFactory
import org.schabi.newpipe.music.ui.theme.ThemeSettingsScreen
import org.schabi.newpipe.music.ui.viewmodel.CommandSnackbarAction
import org.schabi.newpipe.music.ui.viewmodel.CommandUiEvent
import org.schabi.newpipe.music.ui.viewmodel.CommandViewModel
import org.schabi.newpipe.music.ui.viewmodel.DownloadFeedback
import org.schabi.newpipe.music.ui.viewmodel.MusicViewModel
import org.schabi.newpipe.music.ui.viewmodel.SearchSong
import org.schabi.newpipe.music.ui.viewmodel.UpdateCheckResult
import org.schabi.newpipe.music.ui.screens.GitHubSyncScreen

/** A download waiting for the optional "ask where" folder picker before it is queued. */
private sealed interface PendingDownload {
    data class SingleTrack(val track: TrackEntity) : PendingDownload
    data class SearchTrack(val song: SearchSong) : PendingDownload
    data class SongList(val indices: List<Int>) : PendingDownload
    data class PlaylistBatch(
        val tracks: List<TrackEntity>,
        val playlistId: Long?,
        val playlistName: String?
    ) : PendingDownload
}

private fun downloadFeedbackMessage(context: Context, feedback: DownloadFeedback): String {
    val message = when (feedback) {
        DownloadFeedback.STARTED -> R.string.pm_feedback_download_queued
        DownloadFeedback.ALREADY_DOWNLOADED -> R.string.pm_feedback_download_already
        DownloadFeedback.IN_PROGRESS -> R.string.pm_feedback_download_in_progress
        DownloadFeedback.NO_SOURCE -> R.string.pm_feedback_download_no_source
    }
    return context.getString(message)
}

private fun downloadFeedbackAction(context: Context, feedback: DownloadFeedback): String? =
    if (feedback == DownloadFeedback.STARTED) {
        context.getString(R.string.pm_action_view_downloads)
    } else {
        null
    }

private fun downloadBatchMessage(context: Context, queued: Int): String =
    if (queued > 0) {
        context.getString(R.string.pm_feedback_list_download_queued, queued)
    } else {
        context.getString(R.string.pm_feedback_list_download_none)
    }

@Composable
fun MusicApp(
    openUrl: StateFlow<String?>,
    onConsumedUrl: () -> Unit,
    openQuery: StateFlow<String?>,
    onConsumedQuery: () -> Unit,
    onLanguageChange: (String) -> Unit
) {
    val context = LocalContext.current
    val viewModel: MusicViewModel = viewModel()
    val commandViewModel: CommandViewModel = viewModel()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val themeConfig by MusicGraph.preferences.theme.collectAsStateWithLifecycle()
    val downloadQuality by MusicGraph.preferences.downloadQuality.collectAsStateWithLifecycle()
    val sourcePriority by MusicGraph.preferences.sourcePriority.collectAsStateWithLifecycle()
    val downloadAudioTemplate by MusicGraph.preferences.downloadAudioTemplate
        .collectAsStateWithLifecycle()
    val downloadVideoTemplate by MusicGraph.preferences.downloadVideoTemplate
        .collectAsStateWithLifecycle()
    val askWhereToDownload by MusicGraph.preferences.askWhereToDownload
        .collectAsStateWithLifecycle()
    val downloadRules by MusicGraph.preferences.downloadRules.collectAsStateWithLifecycle()
    val language by MusicGraph.preferences.language.collectAsStateWithLifecycle()
    val accountState by viewModel.accountState.collectAsStateWithLifecycle()
    val player by MusicPlayerController.state.collectAsStateWithLifecycle()
    val autoUpdateCheck by MusicGraph.preferences.autoUpdateCheck.collectAsStateWithLifecycle()
    val appVolume by MusicGraph.preferences.appVolume.collectAsStateWithLifecycle()
    val groupParts by MusicGraph.preferences.groupParts.collectAsStateWithLifecycle()
    val deepseekEnabled by MusicGraph.preferences.deepseekEnabled.collectAsStateWithLifecycle()
    val deepseekModel by MusicGraph.preferences.deepseekModel.collectAsStateWithLifecycle()
    val deepseekMonthlyTokenCap by MusicGraph.preferences.deepseekMonthlyTokenCap
        .collectAsStateWithLifecycle()
    val deepseekTokensUsed by MusicGraph.preferences.deepseekTokensUsed
        .collectAsStateWithLifecycle()
    val deepseekLastError by MusicGraph.preferences.deepseekLastError
        .collectAsStateWithLifecycle()
    val discoveryFeed by viewModel.discoveryFeed.collectAsStateWithLifecycle()
    val discoveryRefreshing by viewModel.discoveryRefreshing.collectAsStateWithLifecycle()
    val commandState by commandViewModel.state.collectAsStateWithLifecycle()
    val commandHistory by commandViewModel.history.collectAsStateWithLifecycle()
    val commandVoiceEnabled by commandViewModel.voiceEnabled.collectAsStateWithLifecycle()
    val commandAiEnabled by commandViewModel.aiEnabled.collectAsStateWithLifecycle()
    val commandConfirmDestructive by commandViewModel.confirmDestructive
        .collectAsStateWithLifecycle()
    val commandUndoLabel = stringResource(R.string.pm_command_undo)
    val commandOpenPlaylistLabel = stringResource(R.string.pm_command_open_playlist)
    val commandOpenSearchLabel = stringResource(R.string.pm_command_open_search)
    val commandOpenLibraryLabel = stringResource(R.string.pm_command_open_library)
    val pendingEnrichment by viewModel.pendingEnrichment.collectAsStateWithLifecycle()
    val partCounts by viewModel.partCounts.collectAsStateWithLifecycle()
    val showParts: (TrackEntity) -> Unit = { track ->
        track.remoteUrl?.let { url ->
            viewModel.openParts(track.serviceId, url, track.album.ifBlank { track.title })
        }
    }
    val checkingUpdate by viewModel.checkingUpdate.collectAsStateWithLifecycle()
    val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()

    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val downloadedTracks by viewModel.downloadedTracks.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val recentlyPlayed by viewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val recentlyAdded by viewModel.recentlyAdded.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val localFolders by viewModel.localFolders.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val genres by viewModel.genres.collectAsStateWithLifecycle()
    val genresByTrack by viewModel.genresByTrack.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val searchState by viewModel.search.collectAsStateWithLifecycle()
    val songListState by viewModel.songList.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detailPlaylistId by rememberSaveable { mutableStateOf<Long?>(null) }
    var artistDetailId by rememberSaveable { mutableStateOf<Long?>(null) }
    var genreDetailId by rememberSaveable { mutableStateOf<Long?>(null) }
    var libraryFilter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var favoritesOpen by rememberSaveable { mutableStateOf(false) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showCommandSheet by remember { mutableStateOf(false) }
    var commandLibraryFilter by remember { mutableStateOf<CommandLibraryFilter?>(null) }
    var showDownloadsSheet by remember { mutableStateOf(false) }
    var showDownloadSettings by rememberSaveable { mutableStateOf(false) }
    var showMetadataSettings by rememberSaveable { mutableStateOf(false) }
    var deepseekKeyPresent by remember {
        mutableStateOf(MusicGraph.deepseekKeys.read() != null)
    }
    var lastfmKeyPresent by remember {
        mutableStateOf(MusicGraph.lastfmKeys.hasKey())
    }
    var pendingDownload by remember { mutableStateOf<PendingDownload?>(null) }
    var showSyncScreen by rememberSaveable { mutableStateOf(false) }
    var syncingLinkedPlaylistIds by remember { mutableStateOf(setOf<Long>()) }
    val syncState by MusicGraph.sync.state.collectAsStateWithLifecycle()
    var pendingLoginService by remember { mutableStateOf<MusicAccountService?>(null) }
    var addToPlaylistIds by remember { mutableStateOf<List<Long>?>(null) }
    var addSongsPlaylistId by remember { mutableStateOf<Long?>(null) }
    var actionTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var actionPlaylistId by remember { mutableStateOf<Long?>(null) }
    var genreEditTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var playerArtistName by rememberSaveable { mutableStateOf<String?>(null) }
    var playerArtistProfile by remember { mutableStateOf<ArtistCatalogProfile?>(null) }
    var playerArtistLoading by remember { mutableStateOf(false) }
    var playerArtistRequest by remember { mutableIntStateOf(0) }
    var albumPageSource by remember { mutableStateOf<AlbumPageSource?>(null) }
    var onlineQueueJob by remember { mutableStateOf<Job?>(null) }

    fun clearOnlineArtist() {
        playerArtistName = null
        playerArtistProfile = null
        playerArtistLoading = false
        albumPageSource = null
    }

    fun openArtistFromPlayer() {
        val track = player.current ?: return
        val artist = (track.primaryArtistName?.takeIf { it.isNotBlank() } ?: track.artist).trim()
        if (artist.isEmpty()) {
            return
        }
        showPlayer = false
        artistDetailId = null
        albumPageSource = null
        playerArtistProfile = null
        playerArtistLoading = true
        playerArtistRequest++
        playerArtistName = artist
    }

    fun runOnlineDownload(block: suspend () -> String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val progressJob = launch {
                snackbarHostState.showSnackbar(
                    message = context.getString(R.string.pm_preparing_download),
                    duration = SnackbarDuration.Indefinite
                )
            }
            val message = try {
                block()
            } catch (cancelled: CancellationException) {
                progressJob.cancel()
                throw cancelled
            } catch (error: Exception) {
                "That download failed (${error.javaClass.simpleName})."
            }
            progressJob.cancel()
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    fun playOnlineTracks(artistName: String, titles: List<String>, startIndex: Int) {
        if (titles.isEmpty() || startIndex !in titles.indices) {
            return
        }
        onlineQueueJob?.cancel()
        onlineQueueJob = scope.launch {
            val startTitle = titles[startIndex]
            val startTrack = try {
                MusicGraph.commands.resolveArtistTrack(artistName, startTitle)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                null
            }
            if (startTrack == null) {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.pm_artist_song_unavailable, startTitle)
                )
                return@launch
            }
            // Start the clicked song immediately; the following songs resolve in the background
            // and are appended in order, so the first tap never waits for the whole list.
            viewModel.playTracks(context, listOf(startTrack), 0)
            for (index in startIndex + 1 until titles.size) {
                if (!isActive) {
                    break
                }
                val next = try {
                    MusicGraph.commands.resolveArtistTrack(artistName, titles[index])
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    null
                }
                if (!isActive) {
                    break
                }
                if (MusicPlayerController.state.value.queue.none { it.id == startTrack.id }) {
                    break
                }
                if (next != null) {
                    MusicPlayerController.addToQueue(context, listOf(next))
                }
            }
        }
    }

    val activeDownloads = tracks.count {
        it.downloadState == DOWNLOADING || it.downloadState == DOWNLOAD_QUEUED
    }
    val completedDownloads = tracks.count { it.downloadState == DOWNLOAD_COMPLETED }

    val currentTrackFlow = remember(player.current?.id) {
        player.current?.id?.let { viewModel.track(it) } ?: flowOf(null)
    }
    val currentTrack by currentTrackFlow.collectAsStateWithLifecycle(null)

    // Live download state of the song being played, so the fullscreen player can show feedback
    // while the download runs (queued / progress / failed).
    val currentDownloadState = currentTrack?.downloadState ?: DOWNLOAD_NONE
    val currentDownloadProgress = currentTrack?.downloadProgress ?: 0

    val detailId = detailPlaylistId
    val playlistFlow = remember(detailId) {
        detailId?.let { viewModel.playlist(it) } ?: flowOf(null)
    }
    val playlist by playlistFlow.collectAsStateWithLifecycle(null)
    val detailTracksFlow = remember(detailId) {
        detailId?.let { viewModel.playlistTracks(it) } ?: flowOf(emptyList<TrackEntity>())
    }
    val detailTracks by detailTracksFlow.collectAsStateWithLifecycle(emptyList())

    val artistFlow = remember(artistDetailId) {
        artistDetailId?.let { viewModel.artistDetail(it) } ?: flowOf(null)
    }
    val artistDetail by artistFlow.collectAsStateWithLifecycle(null)
    val genreFlow = remember(genreDetailId) {
        genreDetailId?.let { viewModel.genreDetail(it) } ?: flowOf(null)
    }
    val genreDetail by genreFlow.collectAsStateWithLifecycle(null)

    LaunchedEffect(playerArtistName, playerArtistRequest) {
        val name = playerArtistName ?: return@LaunchedEffect
        playerArtistLoading = true
        playerArtistProfile = null
        val online = try {
            viewModel.artistCatalogProfile(name)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            null
        }
        if (playerArtistName != name) {
            return@LaunchedEffect
        }
        if (online != null && (online.albums.isNotEmpty() || online.topTracks.isNotEmpty())) {
            playerArtistProfile = online
            playerArtistLoading = false
            return@LaunchedEffect
        }
        // An online artist entry with no releases is not useful when the artist is already in the
        // local library; fall through and prefer the existing local detail screen.
        val localId = try {
            viewModel.artistIdByName(name)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            null
        }
        if (playerArtistName != name) {
            return@LaunchedEffect
        }
        if (localId != null) {
            playerArtistName = null
            playerArtistLoading = false
            artistDetailId = localId
        } else if (online != null) {
            playerArtistProfile = online
            playerArtistLoading = false
        } else {
            playerArtistLoading = false
        }
    }

    fun showDownloadFeedback(feedback: DownloadFeedback) {
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = downloadFeedbackMessage(context, feedback),
                actionLabel = downloadFeedbackAction(context, feedback),
                withDismissAction = true,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                showDownloadsSheet = true
            }
        }
    }

    fun runPendingDownload(request: PendingDownload, treeUri: String?) {
        when (request) {
            is PendingDownload.SingleTrack -> viewModel.startDownload(
                context,
                request.track,
                ::showDownloadFeedback,
                treeUri = treeUri
            )

            is PendingDownload.SearchTrack -> viewModel.downloadSearchSong(
                context,
                request.song,
                ::showDownloadFeedback,
                treeUri = treeUri
            )

            is PendingDownload.SongList -> viewModel.downloadSongList(
                context,
                request.indices,
                { queued ->
                    Toast.makeText(
                        context,
                        downloadBatchMessage(context, queued),
                        Toast.LENGTH_SHORT
                    ).show()
                },
                treeUri = treeUri
            )

            is PendingDownload.PlaylistBatch -> viewModel.downloadPlaylistTracks(
                context = context,
                tracks = request.tracks,
                playlistId = request.playlistId,
                playlistName = request.playlistName,
                treeUri = treeUri,
                onQueued = { queued ->
                    scope.launch {
                        snackbarHostState.showSnackbar(downloadBatchMessage(context, queued))
                    }
                }
            )
        }
    }

    val downloadFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val request = pendingDownload
        pendingDownload = null
        if (uri != null && request != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            runPendingDownload(request, uri.toString())
        }
    }

    fun requestDownload(request: PendingDownload) {
        val needsFolder = askWhereToDownload && when (request) {
            is PendingDownload.SingleTrack ->
                request.track.remoteUrl != null &&
                    !MusicGraph.repository.hasLocalSource(request.track)
            else -> true
        }
        if (needsFolder) {
            pendingDownload = request
            downloadFolderLauncher.launch(null)
        } else {
            runPendingDownload(request, null)
        }
    }

    /** Requeues every retryable failed track as one sequential batch. */
    fun retryFailedDownloads(
        failed: List<TrackEntity>,
        playlistId: Long? = null,
        playlistName: String? = null
    ) {
        val retryable = failed.filter { track ->
            track.remoteUrl != null && !MusicGraph.repository.hasLocalSource(track)
        }
        if (retryable.isEmpty()) {
            return
        }
        requestDownload(PendingDownload.PlaylistBatch(retryable, playlistId, playlistName))
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.scanFolder(context, uri.toString())
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.scanFile(context, uri.toString())
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val service = pendingLoginService
        pendingLoginService = null
        if (service == null) {
            return@rememberLauncherForActivityResult
        }
        if (result.resultCode != Activity.RESULT_OK) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.pm_login_failed))
            }
            return@rememberLauncherForActivityResult
        }
        val data = result.data
        val saved = viewModel.saveLogin(
            service,
            data?.getStringExtra("cookies"),
            data?.getStringExtra("pot")
        )
        scope.launch {
            snackbarHostState.showSnackbar(
                context.getString(
                    if (saved) R.string.pm_login_success else R.string.pm_login_failed
                )
            )
        }
    }

    fun launchLogin(service: MusicAccountService) {
        pendingLoginService = service
        loginLauncher.launch(Intent(context, service.loginActivity))
    }

    fun openPlaylistFromCommand(playlistId: Long) {
        showPlayer = false
        showCommandSheet = false
        tab = 3
        detailPlaylistId = playlistId
        artistDetailId = null
        genreDetailId = null
        favoritesOpen = false
        clearOnlineArtist()
    }

    fun openSearchFromCommand(query: String, serviceId: Int?) {
        showPlayer = false
        showCommandSheet = false
        tab = 1
        detailPlaylistId = null
        artistDetailId = null
        genreDetailId = null
        favoritesOpen = false
        clearOnlineArtist()
        if (serviceId != null) {
            viewModel.selectService(serviceId)
        }
        viewModel.searchFor(query)
    }

    fun openLibraryFromCommand(filter: CommandLibraryFilter) {
        showPlayer = false
        showCommandSheet = false
        tab = 2
        detailPlaylistId = null
        artistDetailId = null
        genreDetailId = null
        favoritesOpen = false
        clearOnlineArtist()
        libraryFilter = LibraryFilter.ALL
        commandLibraryFilter = filter
    }

    LaunchedEffect(commandViewModel) {
        commandViewModel.events.collect { event ->
            when (event) {
                is CommandUiEvent.OpenPlaylist -> openPlaylistFromCommand(event.playlistId)
                is CommandUiEvent.OpenSearch -> openSearchFromCommand(event.query, event.serviceId)
                is CommandUiEvent.OpenLibrary -> openLibraryFromCommand(event.filter)
                is CommandUiEvent.DismissSheet -> showCommandSheet = false
                is CommandUiEvent.ShowSnackbar -> {
                    val action = event.action
                    val actionLabel = action?.let { value ->
                        when (value) {
                            CommandSnackbarAction.Undo -> commandUndoLabel
                            is CommandSnackbarAction.OpenPlaylist -> commandOpenPlaylistLabel
                            is CommandSnackbarAction.OpenSearch -> commandOpenSearchLabel
                            is CommandSnackbarAction.OpenLibrary -> commandOpenLibraryLabel
                        }
                    }
                    scope.launch {
                        val result = snackbarHostState.showSnackbar(
                            message = event.message,
                            actionLabel = actionLabel,
                            withDismissAction = true,
                            duration = SnackbarDuration.Short
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            when (val selected = action) {
                                CommandSnackbarAction.Undo -> commandViewModel.undoLast()
                                is CommandSnackbarAction.OpenPlaylist ->
                                    openPlaylistFromCommand(selected.playlistId)
                                is CommandSnackbarAction.OpenSearch ->
                                    openSearchFromCommand(selected.query, selected.serviceId)
                                is CommandSnackbarAction.OpenLibrary ->
                                    openLibraryFromCommand(selected.filter)
                                null -> Unit
                            }
                        }
                    }
                }
            }
        }
    }

    val pendingUrl by openUrl.collectAsStateWithLifecycle()
    LaunchedEffect(pendingUrl) {
        val url = pendingUrl
        if (!url.isNullOrBlank()) {
            tab = 1
            detailPlaylistId = null
            artistDetailId = null
            genreDetailId = null
            favoritesOpen = false
            clearOnlineArtist()
            viewModel.openLink(context, url)
            onConsumedUrl()
        }
    }

    val pendingQuery by openQuery.collectAsStateWithLifecycle()
    LaunchedEffect(pendingQuery) {
        val query = pendingQuery
        if (!query.isNullOrBlank()) {
            tab = 1
            detailPlaylistId = null
            artistDetailId = null
            genreDetailId = null
            favoritesOpen = false
            clearOnlineArtist()
            viewModel.searchFor(query)
            onConsumedQuery()
        }
    }

    LaunchedEffect(player.error) {
        // Error remains visible in the player until the user interacts again.
    }

    BackHandler(enabled = !showPlayer && albumPageSource != null) {
        albumPageSource = null
    }
    BackHandler(
        enabled = !showPlayer && albumPageSource == null && playerArtistName != null
    ) {
        clearOnlineArtist()
    }
    BackHandler(enabled = showCommandSheet) {
        showCommandSheet = false
        commandViewModel.reset()
    }
    BackHandler(enabled = showPlayer) { showPlayer = false }
    BackHandler(
        enabled = !showPlayer && albumPageSource == null &&
            playerArtistName == null && artistDetailId != null
    ) {
        artistDetailId = null
    }
    BackHandler(
        enabled = !showPlayer && albumPageSource == null &&
            playerArtistName == null && artistDetailId == null && genreDetailId != null
    ) {
        genreDetailId = null
    }
    BackHandler(
        enabled = !showPlayer && albumPageSource == null &&
            playerArtistName == null && artistDetailId == null &&
            genreDetailId == null && detailPlaylistId != null
    ) {
        detailPlaylistId = null
    }
    BackHandler(
        enabled = !showPlayer && albumPageSource == null &&
            playerArtistName == null && artistDetailId == null &&
            genreDetailId == null && detailPlaylistId == null && favoritesOpen
    ) {
        favoritesOpen = false
    }
    BackHandler(
        enabled = !showPlayer && albumPageSource == null &&
            playerArtistName == null && artistDetailId == null &&
            genreDetailId == null && detailPlaylistId == null &&
            !favoritesOpen && tab != 0
    ) {
        tab = 0
    }
    BackHandler(enabled = showThemeSheet) {
        showThemeSheet = false
    }
    BackHandler(enabled = showDownloadsSheet) {
        showDownloadsSheet = false
    }
    BackHandler(enabled = showSyncScreen) {
        showSyncScreen = false
    }
    BackHandler(enabled = showDownloadSettings) {
        showDownloadSettings = false
    }
    BackHandler(enabled = showMetadataSettings) {
        showMetadataSettings = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AuroraBackground {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    when {
                        albumPageSource != null -> {
                            AlbumDetailScreen(
                                source = albumPageSource!!,
                                player = player,
                                onBack = { albumPageSource = null },
                                onPlayLocalTrack = { tracks, index ->
                                    viewModel.playTracks(context, tracks, index)
                                },
                                onPlayOnlineTracks = { titles, index, artist ->
                                    playOnlineTracks(artist, titles, index)
                                },
                                onDownloadOnlineTrack = { artist, title ->
                                    runOnlineDownload {
                                        MusicGraph.commands.downloadArtistTrack(artist, title).message
                                    }
                                },
                                onDownloadOnlineAlbum = { artist, albumTitle ->
                                    runOnlineDownload {
                                        MusicGraph.commands
                                            .downloadArtistAlbum(artist, albumTitle)
                                            .message
                                    }
                                }
                            )
                        }

                        playerArtistName != null -> {
                            OnlineArtistScreen(
                                artistName = playerArtistName.orEmpty(),
                                profile = playerArtistProfile,
                                loading = playerArtistLoading,
                                onBack = { clearOnlineArtist() },
                                onPlaySongs = { songs, index ->
                                    playOnlineTracks(
                                        playerArtistName.orEmpty(),
                                        songs.map { it.title },
                                        index
                                    )
                                },
                                onOpenAlbum = { album ->
                                    albumPageSource = AlbumPageSource.Online(album)
                                },
                                onDownloadSong = { song ->
                                    runOnlineDownload {
                                        MusicGraph.commands
                                            .downloadArtistTrack(
                                                playerArtistName.orEmpty(),
                                                song.title
                                            )
                                            .message
                                    }
                                },
                                onDownloadAlbum = { album ->
                                    runOnlineDownload {
                                        MusicGraph.commands
                                            .downloadArtistAlbum(
                                                album.artist.ifBlank {
                                                    playerArtistName.orEmpty()
                                                },
                                                album.title
                                            )
                                            .message
                                    }
                                }
                            )
                        }

                        artistDetailId != null -> {
                            ArtistDetailScreen(
                                detail = artistDetail,
                                player = player,
                                onBack = { artistDetailId = null },
                                onPlayAll = { shown -> viewModel.playTracks(context, shown) },
                                onShuffle = { shown -> viewModel.shuffleTracks(context, shown) },
                                onPlayTrack = { shown, index ->
                                    viewModel.playTracks(context, shown, index)
                                },
                                onTrackMore = { track ->
                                    actionTrack = track
                                    actionPlaylistId = null
                                },
                                genresByTrack = genresByTrack,
                                onOpenAlbum = { album ->
                                    albumPageSource = AlbumPageSource.Local(
                                        album = album,
                                        artist = artistDetail?.artist?.name.orEmpty()
                                    )
                                }
                            )
                        }

                        genreDetailId != null -> {
                            GenreDetailScreen(
                                detail = genreDetail,
                                player = player,
                                onBack = { genreDetailId = null },
                                onOpenArtist = { artistId ->
                                    genreDetailId = null
                                    artistDetailId = artistId
                                },
                                onPlayAll = { shown -> viewModel.playTracks(context, shown) },
                                onShuffle = { shown -> viewModel.shuffleTracks(context, shown) },
                                onPlayTrack = { shown, index ->
                                    viewModel.playTracks(context, shown, index)
                                },
                                onTrackMore = { track ->
                                    actionTrack = track
                                    actionPlaylistId = null
                                },
                                genresByTrack = genresByTrack
                            )
                        }

                        detailId != null -> {
                            PlaylistDetailScreen(
                                playlist = playlist,
                                tracks = detailTracks,
                                player = player,
                                onBack = { detailPlaylistId = null },
                                onPlayAll = { shown -> viewModel.playTracks(context, shown) },
                                onShuffle = { shown -> viewModel.shuffleTracks(context, shown) },
                                onPlayTrack = { shown, index ->
                                    viewModel.playTracks(context, shown, index)
                                },
                                onTrackMore = { track ->
                                    actionTrack = track
                                    actionPlaylistId = detailId
                                },
                                onAddSongs = { addSongsPlaylistId = detailId },
                                onRename = { name -> viewModel.renamePlaylist(detailId, name) },
                                onDelete = {
                                    viewModel.deletePlaylist(detailId)
                                    detailPlaylistId = null
                                },
                                groupParts = groupParts,
                                supportsParts = viewModel::supportsParts,
                                onShowParts = showParts,
                                onAddTracks = { ids -> addToPlaylistIds = ids },
                                onRemoveTracks = { removed ->
                                    removed.forEach { viewModel.removeFromPlaylist(detailId, it.id) }
                                },
                                onDownloadAll = { playlistTracks ->
                                    requestDownload(
                                        PendingDownload.PlaylistBatch(
                                            playlistTracks,
                                            detailId,
                                            playlist?.name
                                        )
                                    )
                                },
                                onRetryFailed = { failed ->
                                    retryFailedDownloads(failed, detailId, playlist?.name)
                                },
                                folderRule = detailId?.let { id ->
                                    downloadRules[DownloadRuleKeys.playlist(id)]
                                },
                                onFolderRuleChange = { template ->
                                    detailId?.let { id ->
                                        MusicGraph.preferences.setDownloadRule(
                                            DownloadRuleKeys.playlist(id),
                                            template
                                        )
                                    }
                                },
                                linkedSourceName = playlist?.remoteServiceId?.let { id ->
                                    viewModel.services.firstOrNull { it.id == id }?.shortName
                                },
                                lastSyncedAt = playlist?.lastSyncedAt ?: 0L,
                                syncingLinked = detailId in syncingLinkedPlaylistIds,
                                onSyncLinked = {
                                    syncingLinkedPlaylistIds = syncingLinkedPlaylistIds + detailId
                                    viewModel.syncLinkedPlaylist(detailId) { message ->
                                        syncingLinkedPlaylistIds =
                                            syncingLinkedPlaylistIds - detailId
                                        scope.launch {
                                            snackbarHostState.showSnackbar(message)
                                        }
                                    }
                                },
                                genresByTrack = genresByTrack
                            )
                        }

                        favoritesOpen -> {
                            FavoritesScreen(
                                tracks = favorites,
                                player = player,
                                onBack = { favoritesOpen = false },
                                onPlayAll = { shown -> viewModel.playTracks(context, shown) },
                                onShuffle = { shown -> viewModel.shuffleTracks(context, shown) },
                                onPlayTrack = { shown, index ->
                                    viewModel.playTracks(context, shown, index)
                                },
                                onTrackMore = { track ->
                                    actionTrack = track
                                    actionPlaylistId = null
                                },
                                onDownloadAll = { likedTracks ->
                                    requestDownload(
                                        PendingDownload.PlaylistBatch(
                                            likedTracks,
                                            null,
                                            context.getString(R.string.pm_liked_songs)
                                        )
                                    )
                                },
                                genresByTrack = genresByTrack
                            )
                        }

                        tab == 0 -> {
                            HomeScreen(
                                services = viewModel.services,
                                playlists = playlists,
                                recentlyPlayed = recentlyPlayed,
                                recentlyAdded = recentlyAdded,
                                discovery = discoveryFeed,
                                discoveryRefreshing = discoveryRefreshing,
                                onOpenSearch = { serviceId ->
                                    viewModel.selectService(serviceId)
                                    tab = 1
                                },
                                onOpenFavorites = { favoritesOpen = true },
                                onOpenLibrary = {
                                    libraryFilter = LibraryFilter.LOCAL
                                    tab = 2
                                },
                                onOpenPlaylist = { id -> detailPlaylistId = id },
                                onPlayTrack = { track ->
                                    viewModel.playTracks(context, listOf(track))
                                },
                                onOpenCommand = { showCommandSheet = true },
                                onRefreshDiscovery = viewModel::refreshDiscovery,
                                onPlayDiscoveryEntry = { entry ->
                                    viewModel.playDiscoveryEntry(context, entry)
                                },
                                onPlayDiscoveryMix = { mix ->
                                    viewModel.playDiscoveryMix(context, mix)
                                },
                                onBinDiscoveryEntry = { entry ->
                                    viewModel.discoverySearchSong(entry)?.let { song ->
                                        requestDownload(PendingDownload.SearchTrack(song))
                                    }
                                },
                                onAddDiscoveryToPlaylist = { entry ->
                                    if (entry.ownership == DiscoveryOwnership.OWNED &&
                                        entry.existingTrackId != null
                                    ) {
                                        addToPlaylistIds = listOf(entry.existingTrackId)
                                    } else {
                                        viewModel.discoverySearchSong(entry)?.let { song ->
                                            viewModel.ensureSearchTrack(song) { track ->
                                                addToPlaylistIds = listOf(track.id)
                                            }
                                        }
                                    }
                                },
                                onUpgradeDiscoveryEntry = { entry ->
                                    val track = entry.existingTrackId
                                        ?.let { id -> tracks.firstOrNull { it.id == id } }
                                    if (track != null) {
                                        requestDownload(PendingDownload.SingleTrack(track))
                                    }
                                },
                                onSkipDiscoveryEntry = { entry ->
                                    viewModel.skipDiscoveryEntry(entry.id)
                                },
                                onHideDiscoveryArtist = { entry ->
                                    viewModel.hideDiscoveryArtist(entry.artist)
                                },
                                onOpenDiscoverySource = { entry ->
                                    val url = entry.resolvedSong?.url ?: entry.queryOrUrl
                                    if (url.startsWith("http://") || url.startsWith("https://")) {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                            )
                                        }
                                    }
                                }
                            )
                        }

                        tab == 1 -> {
                            SearchScreen(
                                state = searchState,
                                services = viewModel.services,
                                recentSearches = recentSearches,
                                onQueryChange = viewModel::onQueryChange,
                                onSubmit = viewModel::search,
                                onSearchFor = viewModel::searchFor,
                                onSelectService = viewModel::selectService,
                                onPlay = { song -> viewModel.playSearchSong(context, song) },
                                onDownload = { song ->
                                    requestDownload(PendingDownload.SearchTrack(song))
                                },
                                onAddToPlaylist = { song ->
                                    viewModel.ensureSearchTrack(song) { track ->
                                        addToPlaylistIds = listOf(track.id)
                                    }
                                },
                                onOpenLink = { url -> viewModel.openLink(context, url) },
                                onLoadMore = viewModel::loadMore,
                                onDeleteHistory = viewModel::deleteSearchHistory,
                                activeDownloads = activeDownloads,
                                onOpenDownloads = { showDownloadsSheet = true },
                                supportsParts = viewModel::supportsParts,
                                onShowParts = { song ->
                                    viewModel.openParts(song.serviceId, song.url, song.title)
                                },
                                partCounts = partCounts,
                                playlists = playlists,
                                onOpenPlaylist = { id -> detailPlaylistId = id }
                            )
                        }

                        tab == 2 -> {
                            LibraryScreen(
                                tracks = tracks,
                                importState = importState,
                                player = player,
                                onImport = { folderLauncher.launch(null) },
                                onImportFile = { fileLauncher.launch(arrayOf("audio/*")) },
                                onCancelImport = { viewModel.cancelImport(context) },
                                onClearImport = viewModel::clearImportStatus,
                                onPlayList = { list, index ->
                                    viewModel.playTracks(context, list, index)
                                },
                                onMore = { track ->
                                    actionTrack = track
                                    actionPlaylistId = null
                                },
                                onPlaySelected = { selected ->
                                    if (selected.isNotEmpty()) {
                                        viewModel.playTracks(context, selected, 0)
                                    }
                                },
                                onFavoriteSelected = { selected ->
                                    viewModel.toggleFavorites(selected)
                                    scope.launch {
                                        val adding = !selected.all { it.isFavorite }
                                        snackbarHostState.showSnackbar(
                                            context.getString(
                                                if (adding) {
                                                    R.string.pm_feedback_favorites_added
                                                } else {
                                                    R.string.pm_feedback_favorites_removed
                                                },
                                                selected.size
                                            )
                                        )
                                    }
                                },
                                onAddSelected = { ids -> addToPlaylistIds = ids },
                                onDeleteSelected = { selected ->
                                    viewModel.deleteTracks(selected)
                                },
                                activeDownloads = activeDownloads,
                                onOpenDownloads = { showDownloadsSheet = true },
                                groupParts = groupParts,
                                supportsParts = viewModel::supportsParts,
                                onShowParts = showParts,
                                folders = localFolders,
                                onRescanFolder = { treeUri ->
                                    viewModel.scanFolder(context, treeUri)
                                },
                                filter = libraryFilter,
                                onFilterChange = { libraryFilter = it },
                                artists = artists,
                                genres = genres,
                                onOpenArtist = { id -> artistDetailId = id },
                                onOpenGenre = { id -> genreDetailId = id },
                                genresByTrack = genresByTrack,
                                onOpenCommand = { showCommandSheet = true },
                                commandFilter = commandLibraryFilter,
                                onClearCommandFilter = { commandLibraryFilter = null }
                            )
                        }

                        tab == 3 -> {
                            PlaylistsScreen(
                                playlists = playlists,
                                favoritesCount = favorites.size,
                                onOpen = { id -> detailPlaylistId = id },
                                onCreate = { name -> viewModel.createPlaylist(name) },
                                onRename = { id, name -> viewModel.renamePlaylist(id, name) },
                                onDelete = { id -> viewModel.deletePlaylist(id) },
                                onOpenFavorites = { favoritesOpen = true },
                                onPlayFavorites = { viewModel.playFavorites(context) },
                                onShuffleFavorites = {
                                    viewModel.playFavorites(context, shuffle = true)
                                }
                            )
                        }

                        else -> {
                            ProfileScreen(
                                stats = stats,
                                playlistCount = playlists.size,
                                downloadsCount = downloadedTracks.size,
                                themeConfig = themeConfig,
                                downloadQuality = downloadQuality,
                                sourcePriority = sourcePriority,
                                onSourcePriorityChange = { priority ->
                                    MusicGraph.preferences.setSourcePriority(priority)
                                },
                                language = language,
                                accountState = accountState,
                                activeDownloads = activeDownloads,
                                onOpenTheme = { showThemeSheet = true },
                                onQualityChange = {
                                    MusicGraph.preferences.setDownloadQuality(it)
                                },
                                onSleepTimer = { showSleepSheet = true },
                                autoUpdateCheck = autoUpdateCheck,
                                checkingUpdate = checkingUpdate,
                                onAutoUpdateChange = {
                                    MusicGraph.preferences.setAutoUpdateCheck(it)
                                },
                                groupParts = groupParts,
                                onGroupPartsChange = { MusicGraph.preferences.setGroupParts(it) },
                                onCheckUpdate = {
                                    viewModel.checkForUpdates(manual = true) { result ->
                                        val message = when (result) {
                                            UpdateCheckResult.AVAILABLE -> null
                                            UpdateCheckResult.UP_TO_DATE ->
                                                R.string.pm_update_up_to_date
                                            UpdateCheckResult.FAILED ->
                                                R.string.pm_update_check_failed
                                        }
                                        if (message != null) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    context.getString(message)
                                                )
                                            }
                                        }
                                    }
                                },
                                onClearHistory = viewModel::clearPlayHistory,
                                onDeleteAll = {
                                    viewModel.deleteTracks(
                                        tracks.filter {
                                            it.type == org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL ||
                                                it.downloadState ==
                                                org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
                                        }
                                    )
                                },
                                onOpenDownloads = { showDownloadsSheet = true },
                                onOpenDownloadSettings = { showDownloadSettings = true },
                                onOpenMetadataSettings = { showMetadataSettings = true },
                                onLanguageChange = onLanguageChange,
                                onLogin = { service -> launchLogin(service) },
                                onLogout = { service ->
                                    viewModel.logout(service)
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.pm_logout_success)
                                        )
                                    }
                                },
                                onSaveManualCookie = { service, cookies, poToken ->
                                    val saved = viewModel.saveLogin(service, cookies, poToken)
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(
                                                if (saved) R.string.pm_login_success
                                                else R.string.pm_login_failed
                                            )
                                        )
                                    }
                                    saved
                                },
                                syncState = syncState,
                                onOpenSync = { showSyncScreen = true },
                                onShowGuide = { MusicGraph.preferences.setOnboardingDone(false) }
                            )
                        }
                    }

                    // The full player lives inside the content area so the bottom navigation
                    // stays visible and tappable while it is open.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showPlayer && player.hasTrack,
                        modifier = Modifier.fillMaxSize(),
                        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                    ) {
                        val partPosition = player.current?.let { track ->
                            remember(track, player.queue, partCounts) {
                                PartGroups.position(
                                    track,
                                    player.queue,
                                    partCounts,
                                    viewModel::supportsParts
                                )
                            }
                        }
                        FullPlayer(
                            state = player,
                            gradient = ColorSchemeFactory.gradientColors(themeConfig),
                            isFavorite = currentTrack?.isFavorite == true,
                            isDownloaded = currentTrack?.let {
                                it.type == org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL ||
                                    it.downloadState ==
                                    org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
                            } == true,
                            downloadState = currentDownloadState,
                            downloadProgress = currentDownloadProgress,
                            artworkTint = themeConfig.artworkTint,
                            onClose = { showPlayer = false },
                            onToggle = { MusicPlayerController.toggle(context) },
                            onNext = { MusicPlayerController.next(context) },
                            onPrevious = { MusicPlayerController.previous(context) },
                            onSwipePrevious = { MusicPlayerController.previousTrack(context) },
                            onSeek = { position -> MusicPlayerController.seekTo(context, position) },
                            onToggleFavorite = { currentTrack?.let { viewModel.toggleFavorite(it) } },
                            onShuffle = { MusicPlayerController.toggleShuffle(context) },
                            onRepeat = {
                                val next = when (player.repeatMode) {
                                    PlaybackQueue.REPEAT_ALL -> PlaybackQueue.REPEAT_ONE
                                    PlaybackQueue.REPEAT_ONE -> PlaybackQueue.REPEAT_OFF
                                    else -> PlaybackQueue.REPEAT_ALL
                                }
                                MusicPlayerController.setRepeatMode(context, next)
                            },
                            onQueue = { showQueueSheet = true },
                            onAddToPlaylist = {
                                player.current?.let { addToPlaylistIds = listOf(it.id) }
                            },
                            onDownload = {
                                currentTrack?.let {
                                    requestDownload(PendingDownload.SingleTrack(it))
                                }
                            },
                            onSleep = { showSleepSheet = true },
                            appVolume = appVolume,
                            onAppVolumeChange = { MusicGraph.preferences.setAppVolume(it) },
                            onArtistClick = { openArtistFromPlayer() },
                            partLabel = partPosition?.let { position ->
                                if (position.count != null) {
                                    stringResource(
                                        R.string.pm_part_position,
                                        position.number,
                                        position.count
                                    )
                                } else {
                                    stringResource(R.string.pm_part_number, position.number)
                                }
                            },
                            onParts = player.current
                                ?.takeIf { partPosition != null }
                                ?.let { track -> { showParts(track) } }
                        )
                    }
                }

                if (!showPlayer) {
                    AnimatedVisibility(
                        visible = player.hasTrack,
                        modifier = Modifier.fillMaxWidth(),
                        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
                    ) {
                        MiniPlayer(
                            state = player,
                            onOpen = { showPlayer = true },
                            onToggle = { MusicPlayerController.toggle(context) },
                            onPrevious = {
                                MusicPlayerController.previousTrack(context)
                            },
                            onNext = { MusicPlayerController.next(context) },
                            onOpenCommand = { showCommandSheet = true }
                        )
                    }
                }
                MusicBottomBar(
                    selected = tab,
                    onSelect = { selected ->
                        tab = selected
                        detailPlaylistId = null
                        artistDetailId = null
                        genreDetailId = null
                        favoritesOpen = false
                        clearOnlineArtist()
                        showPlayer = false
                    }
                )
            }
        }

        if (showSyncScreen) {
            GitHubSyncScreen(onDismiss = { showSyncScreen = false })
        }

        if (showThemeSheet) {
            ThemeSettingsScreen(
                config = themeConfig,
                onDismiss = { showThemeSheet = false },
                onChange = { transform ->
                    MusicGraph.preferences.updateTheme(transform)
                }
            )
        }

        if (showDownloadSettings) {
            DownloadSettingsScreen(
                audioTemplate = downloadAudioTemplate,
                videoTemplate = downloadVideoTemplate,
                askWhereToDownload = askWhereToDownload,
                rules = downloadRules,
                playlists = playlists,
                onAudioTemplateChange = { template ->
                    MusicGraph.preferences.setDownloadAudioTemplate(template)
                },
                onVideoTemplateChange = { template ->
                    MusicGraph.preferences.setDownloadVideoTemplate(template)
                },
                onAskWhereChange = { enabled ->
                    MusicGraph.preferences.setAskWhereToDownload(enabled)
                },
                onRuleChange = { key, template ->
                    MusicGraph.preferences.setDownloadRule(key, template)
                },
                onDismiss = { showDownloadSettings = false }
            )
        }

        if (showMetadataSettings) {
            MetadataEnrichmentScreen(
                enabled = deepseekEnabled,
                keyPresent = deepseekKeyPresent,
                model = deepseekModel,
                monthlyTokenCap = deepseekMonthlyTokenCap,
                tokensUsed = deepseekTokensUsed,
                pendingCount = pendingEnrichment,
                lastError = deepseekLastError,
                onEnabledChange = { enabled ->
                    MusicGraph.preferences.setDeepseekEnabled(enabled)
                    if (enabled) {
                        DeepSeekTagWorker.scheduleIfEnabled(context.applicationContext)
                    } else {
                        DeepSeekTagWorker.cancel(context.applicationContext)
                    }
                },
                onSaveKey = { key ->
                    val saved = MusicGraph.deepseekKeys.write(key)
                    if (saved) {
                        deepseekKeyPresent = true
                        MusicGraph.preferences.setDeepseekLastError(null)
                    }
                    saved
                },
                onCheckKey = {
                    val key = MusicGraph.deepseekKeys.read()
                    if (key.isNullOrBlank()) {
                        DeepSeekKeyCheckResult.Invalid
                    } else {
                        DeepSeekKeyValidator.verify(key)
                    }
                },
                onKeyVerified = {
                    if (deepseekEnabled) {
                        DeepSeekTagWorker.scheduleIfEnabled(context.applicationContext)
                    }
                },
                onClearKey = {
                    MusicGraph.deepseekKeys.clear()
                    deepseekKeyPresent = false
                    MusicGraph.preferences.setDeepseekLastError(null)
                    DeepSeekTagWorker.cancel(context.applicationContext)
                },
                onModelChange = { model -> MusicGraph.preferences.setDeepseekModel(model) },
                onCapChange = { cap -> MusicGraph.preferences.setDeepseekMonthlyTokenCap(cap) },
                onEnrichNow = {
                    if (deepseekEnabled && deepseekKeyPresent) {
                        DeepSeekTagWorker.enqueueNow(context.applicationContext)
                    }
                },
                lastfmKeyPresent = lastfmKeyPresent,
                onSaveLastfmKey = { key ->
                    val saved = MusicGraph.lastfmKeys.write(key)
                    if (saved) {
                        lastfmKeyPresent = true
                    }
                    saved
                },
                onClearLastfmKey = {
                    MusicGraph.lastfmKeys.clear()
                    lastfmKeyPresent = false
                },
                onDismiss = { showMetadataSettings = false }
            )
        }

        // The bottom dock is persistent, so snackbars always sit above the nav bar (and the
        // mini-player when it is showing).
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(
                    bottom = when {
                        showPlayer -> 78.dp
                        player.hasTrack -> 152.dp
                        else -> 78.dp
                    }
                )
        )
    }

    addToPlaylistIds?.let { ids ->
        AddToPlaylistSheet(
            playlists = playlists,
            onDismiss = { addToPlaylistIds = null },
            onSelect = { playlistId ->
                viewModel.addToPlaylist(playlistId, ids)
                addToPlaylistIds = null
                scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.pm_feedback_added_to_playlist, ids.size)
                    )
                }
            },
            onCreate = { name ->
                viewModel.createPlaylist(name) { playlistId ->
                    viewModel.addToPlaylist(playlistId, ids)
                }
                addToPlaylistIds = null
                scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.pm_feedback_added_to_playlist, ids.size)
                    )
                }
            }
        )
    }

    addSongsPlaylistId?.let { playlistId ->
        AddSongsSheet(
            tracks = tracks.filter {
                it.type == org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL ||
                    it.downloadState == org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
            },
            existingIds = detailTracks.map { it.id }.toSet(),
            onDismiss = { addSongsPlaylistId = null },
            onAdd = { newTracks ->
                viewModel.addToPlaylist(playlistId, newTracks.map { it.id })
                scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(
                            R.string.pm_feedback_added_to_playlist,
                            newTracks.size
                        )
                    )
                }
            },
            genresByTrack = genresByTrack
        )
    }

    genreEditTrack?.let { track ->
        val initialGenres by produceState<List<String>?>(initialValue = null, track.id) {
            value = runCatching { viewModel.trackGenreNames(track.id).first() }
                .getOrElse { emptyList() }
        }
        val loadedGenres = initialGenres
        if (loadedGenres != null) {
            GenreEditDialog(
                trackId = track.id,
                trackTitle = track.title,
                initialGenres = loadedGenres,
                onDismiss = { genreEditTrack = null },
                onSave = { names ->
                    viewModel.setTrackGenres(track.id, names)
                    genreEditTrack = null
                }
            )
        }
    }

    actionTrack?.let { track ->
        TrackActionsSheet(
            track = track,
            playlistId = actionPlaylistId,
            onDismiss = { actionTrack = null },
            onPlay = { viewModel.playTracks(context, listOf(track)) },
            onAddToPlaylist = { addToPlaylistIds = listOf(track.id) },
            onToggleFavorite = { viewModel.toggleFavorite(track) },
            onEditGenres = { genreEditTrack = track },
            onDownload = {
                requestDownload(PendingDownload.SingleTrack(track))
            },
            onCancelDownload = { viewModel.cancelDownload(context, track) },
            onRemoveFromPlaylist = {
                actionPlaylistId?.let { viewModel.removeFromPlaylist(it, track.id) }
            },
            onMoveUp = {
                actionPlaylistId?.let { viewModel.movePlaylistTrack(it, track.id, -1) }
            },
            onMoveDown = {
                actionPlaylistId?.let { viewModel.movePlaylistTrack(it, track.id, 1) }
            },
            onDelete = { viewModel.deleteTracks(listOf(track)) },
            onShowParts = track.remoteUrl
                ?.takeIf { viewModel.supportsParts(track.serviceId) }
                ?.let { { showParts(track) } }
        )
    }

    songListState?.let { songList ->
        val songListTracks = remember(tracks, songList.serviceId) {
            tracks.filter { it.type == TRACK_TYPE_STREAM && it.serviceId == songList.serviceId }
                .mapNotNull { track -> track.remoteUrl?.let { it to track } }
                .toMap()
        }
        // The sheet stays open for batch work, so feedback uses toasts: a snackbar would be
        // hidden behind it.
        fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        SongListSheet(
            state = songList,
            tracks = songListTracks,
            onDismiss = viewModel::closeSongList,
            onPlay = { indices, index ->
                viewModel.playSongList(context, indices, index)
                viewModel.closeSongList()
            },
            onDownload = { indices ->
                requestDownload(PendingDownload.SongList(indices))
            },
            onDeleteDownloads = { indices ->
                viewModel.deleteSongListDownloads(context, indices) { deleted ->
                    toast(context.getString(R.string.pm_feedback_downloads_deleted, deleted))
                }
            },
            onMerge = { indices, title, deleteParts ->
                viewModel.mergeSongList(context, indices, title, deleteParts) {
                    toast(context.getString(R.string.pm_feedback_merge_started, indices.size))
                }
            },
            onAddToPlaylist = { indices ->
                viewModel.ensureSongListTracks(indices) { listTracks ->
                    addToPlaylistIds = listTracks.map { it.id }
                }
                viewModel.closeSongList()
            },
            onSavePlaylist = {
                viewModel.saveOrSyncSongListPlaylist { message -> toast(message) }
            }
        )
    }

    if (showDownloadsSheet) {
        DownloadsSheet(
            tracks = tracks,
            onDismiss = { showDownloadsSheet = false },
            onCancel = { track -> viewModel.cancelDownload(context, track) },
            onRetry = { track ->
                requestDownload(PendingDownload.SingleTrack(track))
            },
            onRetryFailed = { failed -> retryFailedDownloads(failed) },
            onDeleteFailed = { failed -> viewModel.clearFailedDownloads(failed) },
            onPlay = { track ->
                viewModel.playTracks(context, listOf(track))
                showDownloadsSheet = false
            },
            genresByTrack = genresByTrack
        )
    }

    if (showQueueSheet) {
        QueueSheet(
            state = player,
            onDismiss = { showQueueSheet = false },
            onSelect = { index ->
                MusicPlayerController.jumpTo(context, index)
                showQueueSheet = false
            },
            onPlayNext = { index -> MusicPlayerController.playNextInQueue(context, index) },
            onMove = { from, to -> MusicPlayerController.moveInQueue(context, from, to) },
            onRemove = { index -> MusicPlayerController.removeFromQueue(context, index) },
            onTrackActions = { track ->
                // The track sheet is composed before this one, so close the queue to show it.
                showQueueSheet = false
                actionTrack = track
                actionPlaylistId = null
            }
        )
    }

    availableUpdate?.let { release ->
        UpdateDialog(
            release = release,
            onDownload = {
                val url = release.downloadUrl ?: release.pageUrl
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
                viewModel.dismissUpdate(skipVersion = false)
            },
            onSkip = { viewModel.dismissUpdate(skipVersion = true) },
            onLater = { viewModel.dismissUpdate(skipVersion = false) }
        )
    }

    if (showSleepSheet) {
        SleepTimerSheet(
            endsAt = player.sleepTimerEndsAt,
            onDismiss = { showSleepSheet = false },
            onSelect = { minutes ->
                MusicPlayerController.setSleepTimer(context, minutes)
            }
        )
    }

    if (showCommandSheet) {
        CommandSheet(
            state = commandState,
            history = commandHistory,
            voiceEnabled = commandVoiceEnabled,
            aiEnabled = commandAiEnabled,
            hasDeepSeekKey = deepseekKeyPresent,
            confirmDestructive = commandConfirmDestructive,
            onVoiceEnabledChange = commandViewModel::setVoiceEnabled,
            onAiEnabledChange = commandViewModel::setAiEnabled,
            onConfirmDestructiveChange = commandViewModel::setConfirmDestructive,
            onClearHistory = commandViewModel::clearHistory,
            onSubmit = commandViewModel::submit,
            onConfirm = commandViewModel::confirm,
            onChoose = commandViewModel::choose,
            onCancel = commandViewModel::cancel,
            onDismiss = {
                showCommandSheet = false
                commandViewModel.reset()
            },
            deepseekTokensUsed = deepseekTokensUsed,
            deepseekMonthlyTokenCap = deepseekMonthlyTokenCap,
            onDownloadAlbums = commandViewModel::downloadAlbums
        )
    }
}
