package org.schabi.newpipe.music.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
import org.schabi.newpipe.music.data.db.LocalFolderEntity
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.commands.CommandLibraryFilter
import org.schabi.newpipe.music.commands.CommandLibraryFilterMatcher
import org.schabi.newpipe.music.data.library.ArtistSummary
import org.schabi.newpipe.music.data.library.GenreSummary
import org.schabi.newpipe.music.local.FolderTreeEntry
import org.schabi.newpipe.music.local.ImportState
import org.schabi.newpipe.music.local.LocalFolderNode
import org.schabi.newpipe.music.local.LocalFolderTree
import org.schabi.newpipe.music.playback.PlayerUiState
import org.schabi.newpipe.music.ui.components.EmptyState
import org.schabi.newpipe.music.stream.PartGroups
import org.schabi.newpipe.music.ui.components.GenreFilterRow
import org.schabi.newpipe.music.ui.components.GlassCard
import org.schabi.newpipe.music.ui.components.PartGroupRow
import org.schabi.newpipe.music.ui.components.filterTracksByGenre
import org.schabi.newpipe.music.ui.components.genresInTracks
import org.schabi.newpipe.music.ui.components.resolveGenreFilter
import org.schabi.newpipe.music.ui.components.SectionTitle
import org.schabi.newpipe.music.ui.components.SongRow
import org.schabi.newpipe.music.ui.components.trackEntries
import org.schabi.newpipe.music.ui.formatBytes
import org.schabi.newpipe.music.ui.formatTotalDuration

enum class LibraryFilter(val labelRes: Int) {
    ALL(R.string.pm_filter_all),
    ARTISTS(R.string.pm_filter_artists),
    GENRES(R.string.pm_filter_genres),
    LOCAL(R.string.pm_filter_local),
    DOWNLOADED(R.string.pm_filter_downloaded),
    RECENT(R.string.pm_filter_recent),
    FAVORITES(R.string.pm_filter_favorites),
    FOLDERS(R.string.pm_filter_folders)
}

enum class LibrarySort(val labelRes: Int) {
    TITLE(R.string.pm_sort_title),
    ARTIST(R.string.pm_sort_artist),
    DURATION(R.string.pm_sort_duration),
    ADDED(R.string.pm_sort_added)
}

@Composable
fun LibraryScreen(
    tracks: List<TrackEntity>,
    importState: ImportState,
    player: PlayerUiState,
    onImport: () -> Unit,
    onImportFile: () -> Unit = {},
    onCancelImport: () -> Unit,
    onClearImport: () -> Unit,
    onPlayList: (List<TrackEntity>, Int) -> Unit,
    onMore: (TrackEntity) -> Unit,
    onPlaySelected: (List<TrackEntity>) -> Unit = {},
    onFavoriteSelected: (List<TrackEntity>) -> Unit = {},
    onAddSelected: (List<Long>) -> Unit,
    onDeleteSelected: (List<TrackEntity>) -> Unit,
    activeDownloads: Int = 0,
    onOpenDownloads: () -> Unit = {},
    groupParts: Boolean = true,
    supportsParts: (Int) -> Boolean = { false },
    onShowParts: (TrackEntity) -> Unit = {},
    folders: List<LocalFolderEntity> = emptyList(),
    onRescanFolder: (String) -> Unit = {},
    filter: LibraryFilter = LibraryFilter.ALL,
    onFilterChange: (LibraryFilter) -> Unit = {},
    artists: List<ArtistSummary> = emptyList(),
    genres: List<GenreSummary> = emptyList(),
    onOpenArtist: (Long) -> Unit = {},
    onOpenGenre: (Long) -> Unit = {},
    genresByTrack: Map<Long, List<String>> = emptyMap(),
    onOpenCommand: () -> Unit = {},
    commandFilter: CommandLibraryFilter? = null,
    onClearCommandFilter: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var sort by remember { mutableStateOf(LibrarySort.TITLE) }
    var query by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf(setOf<Long>()) }
    var sortMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    var folderExpanded by remember { mutableStateOf(setOf<String>()) }
    var knownFolderRoots by remember { mutableStateOf(setOf<String>()) }
    var showSearch by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var genreFilter by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(filter, commandFilter) {
        genreFilter = null
        if (commandFilter != null) {
            query = ""
            showSearch = false
        }
    }

    val offline = tracks.filter {
        it.type == TRACK_TYPE_LOCAL || it.downloadState == DOWNLOAD_COMPLETED
    }
    val commandFiltered = remember(tracks, commandFilter, genresByTrack) {
        commandFilter?.let { filter ->
            val now = System.currentTimeMillis()
            val artistIds = if (filter is CommandLibraryFilter.ArtistsNotPlayed) {
                CommandLibraryFilterMatcher.artistsNotPlayedTrackIds(tracks, filter.days, now)
            } else {
                null
            }
            tracks.filter { track ->
                if (filter is CommandLibraryFilter.ArtistsNotPlayed) {
                    track.id in artistIds.orEmpty()
                } else {
                    CommandLibraryFilterMatcher.matches(
                        track = track,
                        filter = filter,
                        genres = genresByTrack[track.id].orEmpty(),
                        now = now
                    )
                }
            }
        }
    }
    val filtered = remember(tracks, filter, sort, query, commandFiltered) {
        val base = (commandFiltered ?: when (filter) {
            LibraryFilter.ALL -> offline
            LibraryFilter.LOCAL -> offline.filter { it.type == TRACK_TYPE_LOCAL }
            LibraryFilter.DOWNLOADED -> offline.filter { it.downloadState == DOWNLOAD_COMPLETED }
            LibraryFilter.RECENT -> offline
            LibraryFilter.FAVORITES -> tracks.filter { it.isFavorite }
            LibraryFilter.FOLDERS, LibraryFilter.ARTISTS, LibraryFilter.GENRES -> emptyList()
        }).filter {
            query.isBlank() ||
                it.title.contains(query, true) ||
                it.artist.contains(query, true) ||
                it.album.contains(query, true)
        }
        when (sort) {
            LibrarySort.TITLE -> base.sortedBy { it.title.lowercase() }
            LibrarySort.ARTIST -> base.sortedBy { it.artist.lowercase() }
            LibrarySort.DURATION -> base.sortedByDescending { it.durationMs }
            LibrarySort.ADDED -> base.sortedByDescending { it.addedAt }
        }
    }

    val filteredArtists = remember(artists, query) {
        val needle = query.trim()
        artists.filter { needle.isEmpty() || it.name.contains(needle, ignoreCase = true) }
    }
    val filteredGenres = remember(genres, query) {
        val needle = query.trim()
        genres.filter { needle.isEmpty() || it.name.contains(needle, ignoreCase = true) }
    }

    val availableGenres = remember(filtered, genresByTrack) {
        genresInTracks(filtered, genresByTrack)
    }
    val selectedGenre = resolveGenreFilter(availableGenres, genreFilter)
    val visibleTracks = remember(filtered, genresByTrack, selectedGenre) {
        filterTracksByGenre(filtered, genresByTrack, selectedGenre)
    }

    val entries = remember(visibleTracks, groupParts) {
        PartGroups.group(visibleTracks, groupParts, supportsParts)
    }
    // Songs in the order they are listed, with the parts of a video next to each other.
    val listed = remember(entries) { entries.flatMap { it.tracks } }

    val localFolderTracks = remember(tracks) {
        tracks.filter {
            it.type == TRACK_TYPE_LOCAL && it.treeUri != null && !it.isMissing
        }
    }
    val folderAvailableGenres = remember(localFolderTracks, genresByTrack) {
        genresInTracks(localFolderTracks, genresByTrack)
    }
    val folderSelectedGenre = resolveGenreFilter(folderAvailableGenres, genreFilter)
    val folderTree = remember(folders, localFolderTracks, genresByTrack, folderSelectedGenre) {
        LocalFolderTree.build(
            folders,
            filterTracksByGenre(localFolderTracks, genresByTrack, folderSelectedGenre)
        )
    }
    val folderEntries = remember(folderTree, folderExpanded) {
        LocalFolderTree.flatten(folderTree, folderExpanded)
    }
    LaunchedEffect(folders) {
        // New roots start open; later rescan list updates must not reopen a root the user closed.
        val currentRoots = folders.map { it.treeUri }.toSet()
        folderExpanded = folderExpanded + (currentRoots - knownFolderRoots)
        knownFolderRoots = currentRoots
    }

    fun toggle(ids: Collection<Long>) {
        selection = if (ids.all { it in selection }) selection - ids.toSet() else selection + ids
    }

    val selectedTracks = tracks.filter { it.id in selection }
    val allFilteredSelected = visibleTracks.isNotEmpty() &&
        visibleTracks.all { it.id in selection }
    val allSelectedFavorites = selectedTracks.isNotEmpty() && selectedTracks.all { it.isFavorite }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (commandFilter != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.pm_command_filter_active,
                            commandFilter.label
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.primary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClearCommandFilter) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.pm_action_clear),
                            tint = colors.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.pm_library_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onOpenCommand) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.pm_command_title),
                        tint = colors.onSurface
                    )
                }
                if (activeDownloads > 0) {
                    IconButton(onClick = onOpenDownloads) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = stringResource(R.string.pm_action_view_downloads),
                            tint = colors.onSurface
                        )
                    }
                }
                IconButton(onClick = {
                    if (showSearch) {
                        showSearch = false
                        query = ""
                    } else {
                        showSearch = true
                    }
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.pm_search_library_hint),
                        tint = colors.onSurface
                    )
                }
                Box {
                    IconButton(onClick = { addMenu = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.pm_action_add),
                            tint = colors.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = addMenu,
                        onDismissRequest = { addMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.pm_action_add_folder)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                            },
                            onClick = {
                                addMenu = false
                                onImport()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.pm_action_add_file)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null)
                            },
                            onClick = {
                                addMenu = false
                                onImportFile()
                            }
                        )
                    }
                }
            }
        }

        item {
            if (importState.running) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = colors.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (importState.total == 0) {
                                    stringResource(R.string.pm_import_scanning)
                                } else {
                                    stringResource(
                                        R.string.pm_scan_progress,
                                        importState.current,
                                        importState.total
                                    )
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface
                            )
                            Text(
                                text = importState.currentName.ifBlank {
                                    stringResource(R.string.pm_import_preparing)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(onClick = onCancelImport) {
                            Text(stringResource(R.string.pm_action_cancel))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (importState.total == 0) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { importState.fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                    }
                }
            } else if (importState.finished) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = importState.error
                                    ?: stringResource(R.string.pm_scan_complete),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface
                            )
                            Text(
                                text = stringResource(
                                    R.string.pm_scan_summary,
                                    importState.added,
                                    importState.updated,
                                    importState.skipped,
                                    importState.missing,
                                    importState.failed
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onClearImport) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.pm_action_close)
                            )
                        }
                    }
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LibraryFilter.entries.toList()) { item ->
                    FilterPill(
                        label = stringResource(item.labelRes),
                        selected = filter == item,
                        onClick = { onFilterChange(item) }
                    )
                }
            }
        }

        if (filter == LibraryFilter.FOLDERS) {
            if (folders.isNotEmpty()) {
                item {
                    GenreFilterRow(
                        availableGenres = folderAvailableGenres,
                        selectedGenre = folderSelectedGenre,
                        onSelectGenre = { genreFilter = it }
                    )
                }
            }
            if (folderEntries.isEmpty()) {
                item {
                    EmptyState(
                        title = stringResource(R.string.pm_folders_empty_title),
                        description = stringResource(R.string.pm_folders_empty_desc),
                        icon = Icons.Rounded.FolderOpen,
                        actionLabel = stringResource(R.string.pm_action_add_folder),
                        onAction = onImport
                    )
                }
            } else {
                item {
                    SectionTitle(title = stringResource(R.string.pm_folders_title))
                }
                items(
                    items = folderEntries,
                    key = { entry ->
                        when (entry) {
                            is FolderTreeEntry.Folder -> "folder:${entry.node.key}"
                            is FolderTreeEntry.Song ->
                                "song:${entry.folder.key}:${entry.track.id}"
                        }
                    }
                ) { entry ->
                    when (entry) {
                        is FolderTreeEntry.Folder -> FolderRow(
                            node = entry.node,
                            depth = entry.depth,
                            expanded = entry.node.key in folderExpanded,
                            onToggle = {
                                folderExpanded = if (entry.node.key in folderExpanded) {
                                    folderExpanded - entry.node.key
                                } else {
                                    folderExpanded + entry.node.key
                                }
                            },
                            onPlay = { onPlayList(entry.node.allTracks, 0) },
                            onRescan = { onRescanFolder(entry.node.rootUri) }
                        )

                        is FolderTreeEntry.Song -> {
                            val tracksInFolder = entry.folder.allTracks
                            Box(modifier = Modifier.padding(start = (entry.depth * 14).dp)) {
                                SongRow(
                                    track = entry.track,
                                    isCurrent = player.current?.id == entry.track.id,
                                    isPlaying = player.isPlaying,
                                    onClick = {
                                        val index = tracksInFolder.indexOfFirst {
                                            it.id == entry.track.id
                                        }
                                        if (index >= 0) {
                                            onPlayList(tracksInFolder, index)
                                        }
                                    },
                                    onMore = { onMore(entry.track) }
                                )
                            }
                        }
                    }
                }
            }
        } else if (filter == LibraryFilter.ARTISTS) {
            if (showSearch) {
                item { LibrarySearchField(query, { query = it }) }
            }
            if (filteredArtists.isEmpty()) {
                item {
                    EmptyState(
                        title = stringResource(
                            if (artists.isEmpty()) R.string.pm_artists_empty_title
                            else R.string.pm_artists_no_match
                        ),
                        description = stringResource(R.string.pm_artists_empty_desc),
                        icon = Icons.Rounded.Person
                    )
                }
            } else {
                item {
                    Text(
                        text = stringResource(R.string.pm_artists_count, filteredArtists.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant
                    )
                }
                items(filteredArtists, key = { it.artistId }) { artist ->
                    LibraryArtistRow(
                        artist = artist,
                        onClick = { onOpenArtist(artist.artistId) }
                    )
                }
            }
        } else if (filter == LibraryFilter.GENRES) {
            if (showSearch) {
                item { LibrarySearchField(query, { query = it }) }
            }
            if (filteredGenres.isEmpty()) {
                item {
                    EmptyState(
                        title = stringResource(
                            if (genres.isEmpty()) R.string.pm_genres_empty_title
                            else R.string.pm_genres_no_match
                        ),
                        description = stringResource(R.string.pm_genres_empty_desc),
                        icon = Icons.Rounded.MusicNote
                    )
                }
            } else {
                item {
                    Text(
                        text = stringResource(R.string.pm_genres_count, filteredGenres.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant
                    )
                }
                items(filteredGenres, key = { it.genreId }) { genre ->
                    LibraryGenreRow(
                        genre = genre,
                        onClick = { onOpenGenre(genre.genreId) }
                    )
                }
            }
        } else {
        item {
            if (showSearch) {
                LibrarySearchField(query, { query = it })
            }
        }

        item {
            GenreFilterRow(
                availableGenres = availableGenres,
                selectedGenre = selectedGenre,
                onSelectGenre = { genreFilter = it }
            )
        }

        item {
            AnimatedVisibility(visible = selection.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = colors.primary.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(
                                R.string.pm_selected_count,
                                selection.size
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = {
                                selection = if (allFilteredSelected) {
                                    emptySet()
                                } else {
                                    visibleTracks.map { it.id }.toSet()
                                }
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SelectAll,
                                contentDescription = stringResource(R.string.pm_action_select_all),
                                tint = colors.primary
                            )
                        }
                        IconButton(
                            onClick = { onPlaySelected(selectedTracks) },
                            enabled = selectedTracks.isNotEmpty(),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.pm_action_play_selected),
                                tint = colors.primary
                            )
                        }
                        IconButton(
                            onClick = { onFavoriteSelected(selectedTracks) },
                            enabled = selectedTracks.isNotEmpty(),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = if (allSelectedFavorites) {
                                    Icons.Rounded.Favorite
                                } else {
                                    Icons.Rounded.FavoriteBorder
                                },
                                contentDescription = stringResource(
                                    if (allSelectedFavorites) {
                                        R.string.pm_action_unfavorite
                                    } else {
                                        R.string.pm_action_favorite
                                    }
                                ),
                                tint = colors.primary
                            )
                        }
                        IconButton(
                            onClick = {
                                onAddSelected(selection.toList())
                                selection = emptySet()
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlaylistAdd,
                                contentDescription = stringResource(R.string.pm_action_add_to_playlist),
                                tint = colors.primary
                            )
                        }
                        IconButton(
                            onClick = { confirmDelete = true },
                            enabled = selectedTracks.isNotEmpty(),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = stringResource(R.string.pm_action_delete),
                                tint = colors.error
                            )
                        }
                        IconButton(
                            onClick = { selection = emptySet() },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.pm_action_cancel_selection),
                                tint = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (visibleTracks.isEmpty()) {
            item {
                val favorites = filter == LibraryFilter.FAVORITES
                EmptyState(
                    title = stringResource(
                        if (favorites) R.string.pm_library_empty_fav_title
                        else R.string.pm_library_empty_title
                    ),
                    description = stringResource(
                        if (favorites) R.string.pm_library_empty_fav_desc
                        else R.string.pm_library_empty_desc
                    ),
                    icon = Icons.Rounded.LibraryMusic,
                    actionLabel = if (favorites) {
                        null
                    } else {
                        stringResource(R.string.pm_action_add_folder)
                    },
                    onAction = if (favorites) null else onImport
                )
            }
        } else {
            if (visibleTracks.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pm_tracks_count, visibleTracks.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            IconButton(
                                onClick = { sortMenu = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sort,
                                    contentDescription = stringResource(R.string.pm_sort_title),
                                    tint = colors.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenu,
                                onDismissRequest = { sortMenu = false }
                            ) {
                                LibrarySort.entries.toList().forEach { item ->
                                    val label = stringResource(item.labelRes)
                                    DropdownMenuItem(
                                        text = { Text(if (sort == item) "✓ $label" else label) },
                                        onClick = {
                                            sort = item
                                            sortMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val songRow: @Composable (TrackEntity) -> Unit = { track ->
                SongRow(
                    track = track,
                    isCurrent = player.current?.id == track.id,
                    isPlaying = player.isPlaying,
                    selected = track.id in selection,
                    onClick = {
                        if (selection.isNotEmpty()) {
                            toggle(listOf(track.id))
                        } else {
                            onPlayList(listed, listed.indexOf(track))
                        }
                    },
                    onLongClick = { toggle(listOf(track.id)) },
                    onMore = { onMore(track) }
                )
            }
            trackEntries(
                entries = entries,
                expanded = expanded,
                song = songRow,
                part = songRow,
                group = { group ->
                    val ids = group.tracks.map { it.id }
                    PartGroupRow(
                        entry = group,
                        expanded = group.key in expanded,
                        isCurrent = player.current?.id in ids,
                        selected = ids.all { it in selection },
                        onClick = {
                            if (selection.isNotEmpty()) {
                                toggle(ids)
                            } else {
                                expanded = if (group.key in expanded) {
                                    expanded - group.key
                                } else {
                                    expanded + group.key
                                }
                            }
                        },
                        onLongClick = { toggle(ids) },
                        onPlay = { onPlayList(group.tracks, 0) },
                        onAddToPlaylist = { onAddSelected(ids) },
                        onShowParts = { onShowParts(group.tracks.first()) },
                        onRemove = {
                            selection = ids.toSet()
                            confirmDelete = true
                        },
                        removeLabel = stringResource(R.string.pm_action_delete)
                    )
                }
            )
        }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.pm_delete_selected_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.pm_delete_selected_message_inplace,
                        selectedTracks.size
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteSelected(selectedTracks)
                    selection = emptySet()
                    confirmDelete = false
                }) {
                    Text(
                        stringResource(R.string.pm_action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.pm_action_cancel))
                }
            }
        )
    }
}

@Composable
private fun LibrarySearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.pm_library_search_hint)) },
        leadingIcon = {
            Icon(Icons.Rounded.Search, contentDescription = null)
        },
        singleLine = true,
        shape = RoundedCornerShape(8.dp)
    )
}

@Composable
private fun LibraryArtistRow(artist: ArtistSummary, onClick: () -> Unit) {
    val context = LocalContext.current
    LibraryGroupRow(
        name = artist.name,
        summary = stringResource(
            R.string.pm_playlist_summary,
            artist.trackCount,
            formatTotalDuration(context, artist.totalDurationMs)
        ),
        icon = Icons.Rounded.Person,
        onClick = onClick
    )
}

@Composable
private fun LibraryGenreRow(genre: GenreSummary, onClick: () -> Unit) {
    val context = LocalContext.current
    LibraryGroupRow(
        name = genre.name,
        summary = stringResource(
            R.string.pm_genre_summary,
            genre.trackCount,
            genre.playCount,
            formatTotalDuration(context, genre.totalDurationMs)
        ),
        icon = Icons.Rounded.MusicNote,
        onClick = onClick
    )
}

@Composable
private fun LibraryGroupRow(
    name: String,
    summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(colors.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun FolderRow(
    node: LocalFolderNode,
    depth: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPlay: () -> Unit,
    onRescan: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onToggle() }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.width((depth * 14).dp))
        IconButton(onClick = onToggle, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                contentDescription = stringResource(
                    if (expanded) R.string.pm_folder_collapse else R.string.pm_folder_expand
                ),
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        Icon(
            imageVector = if (expanded) Icons.Rounded.FolderOpen else Icons.Rounded.Folder,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = node.name.ifBlank { stringResource(R.string.pm_local_music) },
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.pm_tracks_count, node.trackCount),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (depth == 0) {
            IconButton(onClick = onRescan, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.pm_folder_rescan),
                    tint = colors.onSurfaceVariant
                )
            }
        }
        IconButton(
            onClick = onPlay,
            enabled = node.allTracks.isNotEmpty(),
            modifier = Modifier.size(38.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.pm_folder_play),
                tint = if (node.allTracks.isNotEmpty()) colors.primary else colors.outline
            )
        }
    }
}

@Composable
private fun StatBlock(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .clip(CircleShape)
            .clickable { onClick() },
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}
