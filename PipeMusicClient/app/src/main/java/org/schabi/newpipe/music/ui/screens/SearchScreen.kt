package org.schabi.newpipe.music.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.data.db.PlaylistWithCount
import org.schabi.newpipe.music.data.db.SearchHistoryEntity
import org.schabi.newpipe.music.linked.PlaylistLinks
import org.schabi.newpipe.music.stream.MusicService
import org.schabi.newpipe.music.stream.PartGroups
import org.schabi.newpipe.music.ui.components.Artwork
import org.schabi.newpipe.music.ui.components.EmptyState
import org.schabi.newpipe.music.ui.components.PartsArtwork
import org.schabi.newpipe.music.ui.components.ServiceChip
import org.schabi.newpipe.music.ui.components.TileStyle
import org.schabi.newpipe.music.ui.components.partsSubtitle
import org.schabi.newpipe.music.ui.formatDuration
import org.schabi.newpipe.music.ui.viewmodel.SearchSong
import org.schabi.newpipe.music.ui.viewmodel.SearchUiState

@Composable
fun SearchScreen(
    state: SearchUiState,
    services: List<MusicService>,
    recentSearches: List<SearchHistoryEntity>,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onSearchFor: (String) -> Unit,
    onSelectService: (Int) -> Unit,
    onPlay: (SearchSong) -> Unit,
    onDownload: (SearchSong) -> Unit,
    onAddToPlaylist: (SearchSong) -> Unit,
    onOpenLink: (String) -> Unit,
    onLoadMore: () -> Unit,
    onDeleteHistory: (String, Int) -> Unit,
    activeDownloads: Int = 0,
    onOpenDownloads: () -> Unit = {},
    supportsParts: (Int) -> Boolean = { false },
    onShowParts: (SearchSong) -> Unit = {},
    /** Part counts by [PartGroups.key]; a count of 2 or more marks a multi-part video. */
    partCounts: Map<String, Int> = emptyMap(),
    playlists: List<PlaylistWithCount> = emptyList(),
    onOpenPlaylist: (Long) -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val submitQuery: () -> Unit = {
        val query = state.query.trim()
        focusManager.clearFocus()
        if (PlaylistLinks.isLink(query)) {
            onOpenLink(PlaylistLinks.normalizeLink(query))
        } else {
            onSubmit()
        }
    }
    val landing = state.query.isBlank() && state.songs.isEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.pm_search_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (activeDownloads > 0) {
                    IconButton(onClick = onOpenDownloads) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = stringResource(R.string.pm_action_view_downloads),
                            tint = colors.onSurface
                        )
                    }
                }
            }

            SearchField(
                query = state.query,
                loading = state.loading,
                onQueryChange = onQueryChange,
                onSubmit = submitQuery,
                focusRequester = focusRequester
            )

            if (PlaylistLinks.isLink(state.query)) {
                TextButton(onClick = {
                    focusManager.clearFocus()
                    onOpenLink(state.query.trim())
                }) {
                    Text(stringResource(R.string.pm_search_open_link))
                }
            }
        }

        if (landing) {
            SearchLanding(
                services = services,
                selectedServiceId = state.serviceId,
                playlists = playlists,
                recentSearches = recentSearches,
                onPickService = { serviceId ->
                    onSelectService(serviceId)
                    focusRequester.requestFocus()
                    keyboardController?.show()
                },
                onOpenPlaylist = onOpenPlaylist,
                onSearchFor = onSearchFor,
                onDeleteHistory = onDeleteHistory,
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        } else {
            LazyRow(
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(services) { service ->
                    ServiceChip(
                        label = service.shortName,
                        selected = state.serviceId == service.id,
                        onClick = { onSelectService(service.id) }
                    )
                }
            }
            SearchResults(
                state = state,
                partCounts = partCounts,
                onPlay = onPlay,
                onDownload = onDownload,
                onAddToPlaylist = onAddToPlaylist,
                onLoadMore = onLoadMore,
                onSubmit = onSubmit,
                supportsParts = supportsParts,
                onShowParts = onShowParts,
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    loading: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester
) {
    val ink = Color(0xFF121212)
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        placeholder = {
            Text(
                text = stringResource(R.string.pm_search_placeholder_spotify),
                color = Color(0xFF5F5F5F),
                style = MaterialTheme.typography.bodyLarge
            )
        },
        leadingIcon = {
            IconButton(onClick = onSubmit) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.pm_search_title),
                    tint = ink
                )
            }
        },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.pm_action_clear),
                            tint = ink
                        )
                    }
                }
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .size(20.dp),
                        strokeWidth = 2.dp,
                        color = ink
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(8.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            disabledContainerColor = Color.White,
            focusedTextColor = ink,
            unfocusedTextColor = ink,
            disabledTextColor = ink,
            cursorColor = ink,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            focusedPlaceholderColor = Color(0xFF5F5F5F),
            unfocusedPlaceholderColor = Color(0xFF5F5F5F),
            focusedLeadingIconColor = ink,
            unfocusedLeadingIconColor = ink,
            focusedTrailingIconColor = ink,
            unfocusedTrailingIconColor = ink
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() })
    )
}

@Composable
private fun SearchLanding(
    services: List<MusicService>,
    selectedServiceId: Int,
    playlists: List<PlaylistWithCount>,
    recentSearches: List<SearchHistoryEntity>,
    onPickService: (Int) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onSearchFor: (String) -> Unit,
    onDeleteHistory: (String, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.pm_search_browse_all),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface
            )
        }
        items(services.chunked(2)) { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { service ->
                    ServiceTile(
                        service = service,
                        index = services.indexOf(service),
                        selected = service.id == selectedServiceId,
                        onClick = { onPickService(service.id) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        if (playlists.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.pm_search_jump_back),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(playlists.take(8)) { playlist ->
                        SearchPlaylistCard(playlist = playlist) {
                            onOpenPlaylist(playlist.id)
                        }
                    }
                }
            }
        }

        if (recentSearches.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.pm_search_recent),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface
                )
            }
            items(
                items = recentSearches.take(8),
                key = { history -> "${history.query}|${history.serviceId}" }
            ) { history ->
                RecentSearchRow(
                    history = history,
                    onClick = { onSearchFor(history.query) },
                    onDelete = { onDeleteHistory(history.query, history.serviceId) }
                )
            }
        }
    }
}

@Composable
private fun ServiceTile(
    service: MusicService,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .height(88.dp)
            .clip(shape)
            .background(Brush.linearGradient(TileStyle.serviceColors(index, service.shortName)))
            .then(
                if (selected) {
                    Modifier.border(
                        2.dp,
                        MaterialTheme.colorScheme.onSurface,
                        shape
                    )
                } else {
                    Modifier
                }
            )
            .clickable { onClick() }
    ) {
        Text(
            text = service.shortName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        )
        Text(
            text = service.shortName.take(1).uppercase(),
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 58.sp),
            fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = 0.22f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 12.dp)
        )
    }
}

@Composable
private fun SearchPlaylistCard(playlist: PlaylistWithCount, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(142.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
    ) {
        Artwork(
            source = playlist.coverUrl,
            modifier = Modifier
                .width(142.dp)
                .height(142.dp),
            shape = RoundedCornerShape(6.dp),
            size = 220.dp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.pm_tracks_short, playlist.trackCount),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RecentSearchRow(
    history: SearchHistoryEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = history.query,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onDelete) {
            Text(
                text = stringResource(R.string.pm_action_delete),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SearchResults(
    state: SearchUiState,
    partCounts: Map<String, Int>,
    onPlay: (SearchSong) -> Unit,
    onDownload: (SearchSong) -> Unit,
    onAddToPlaylist: (SearchSong) -> Unit,
    onLoadMore: () -> Unit,
    onSubmit: () -> Unit,
    supportsParts: (Int) -> Boolean,
    onShowParts: (SearchSong) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 28.dp)
    ) {
        if (state.loading && state.songs.isEmpty()) {
            items(6) { SkeletonRow() }
        }
        items(state.songs) { song ->
            SearchResultRow(
                song = song,
                partCount = partCounts[PartGroups.key(song.serviceId, song.url)],
                onPlay = { onPlay(song) },
                onDownload = { onDownload(song) },
                onAddToPlaylist = { onAddToPlaylist(song) },
                onShowParts = if (supportsParts(song.serviceId)) {
                    { onShowParts(song) }
                } else {
                    null
                }
            )
        }
        if (state.loadingMore) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        } else if (state.nextPage != null) {
            item {
                TextButton(
                    onClick = onLoadMore,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.pm_search_load_more))
                }
            }
        }
        if (state.error != null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error
                    )
                    TextButton(onClick = onSubmit) {
                        Text(stringResource(R.string.pm_action_retry))
                    }
                }
            }
        }
        if (state.searchSubmitted && !state.loading && state.songs.isEmpty() && state.error == null) {
            item {
                EmptyState(
                    title = stringResource(R.string.pm_search_no_result_title),
                    description = stringResource(R.string.pm_search_no_result_desc),
                    icon = Icons.Rounded.SearchOff
                )
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    song: SearchSong,
    partCount: Int?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShowParts: (() -> Unit)?
) {
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onPlay() }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val multiPart = partCount != null && partCount >= 2 && onShowParts != null
        PartsArtwork(source = song.thumbnailUrl, partCount = partCount)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (multiPart) {
                    partsSubtitle(song.artist, partCount ?: 0)
                } else {
                    song.artist.ifBlank { stringResource(R.string.pm_unknown_artist) }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (multiPart) colors.primary else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatDuration(song.durationMs),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant
        )
        // A multi-part video leads to its parts: downloading would only fetch the first one.
        if (multiPart && onShowParts != null) {
            IconButton(onClick = onShowParts, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = Icons.Rounded.ViewList,
                    contentDescription = stringResource(R.string.pm_action_all_parts),
                    tint = colors.primary
                )
            }
        } else {
            IconButton(onClick = onDownload, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = stringResource(R.string.pm_action_download_audio),
                    tint = colors.primary
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.pm_action_more),
                    tint = colors.onSurfaceVariant
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.pm_action_play)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    },
                    onClick = {
                        menu = false
                        onPlay()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.pm_action_download_audio)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null)
                    },
                    onClick = {
                        menu = false
                        onDownload()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.pm_action_add_to_playlist)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.PlaylistAdd, contentDescription = null)
                    },
                    onClick = {
                        menu = false
                        onAddToPlaylist()
                    }
                )
                if (onShowParts != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.pm_action_all_parts)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.ViewList, contentDescription = null)
                        },
                        onClick = {
                            menu = false
                            onShowParts()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SkeletonRow() {
    val colors = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(4.dp))
                .alpha(alpha)
                .background(colors.surfaceContainerHigh)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .alpha(alpha)
                    .background(colors.surfaceContainerHigh)
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(11.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .alpha(alpha)
                    .background(colors.surfaceContainerHigh)
            )
        }
    }
}
