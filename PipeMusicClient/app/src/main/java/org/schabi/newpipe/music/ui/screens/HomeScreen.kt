package org.schabi.newpipe.music.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.data.db.PlaylistWithCount
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.discovery.DiscoveryEntry
import org.schabi.newpipe.music.discovery.DiscoveryFeed
import org.schabi.newpipe.music.discovery.DiscoveryMix
import org.schabi.newpipe.music.stream.MusicService
import org.schabi.newpipe.music.ui.components.Artwork
import org.schabi.newpipe.music.ui.components.DiscoverySection
import org.schabi.newpipe.music.ui.components.ServiceChip
import org.schabi.newpipe.music.ui.components.TileStyle

private data class HomeShortcut(
    val title: String,
    val cover: String?,
    val icon: ImageVector,
    val colors: List<Color>,
    val onClick: () -> Unit
)

/**
 * Spotify-style Home: platform pill shortcuts at the top, a two-column quick-access grid
 * (Liked Songs, Local files and playlists), a Discover block, then horizontal Recently played /
 * Recently added rows. There is deliberately no app title, greeting or search bar here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    services: List<MusicService>,
    playlists: List<PlaylistWithCount>,
    recentlyPlayed: List<TrackEntity>,
    recentlyAdded: List<TrackEntity>,
    discovery: DiscoveryFeed,
    discoveryRefreshing: Boolean,
    onOpenSearch: (Int) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onRefreshDiscovery: () -> Unit,
    onOpenCommand: () -> Unit = {},
    onPlayDiscoveryEntry: (DiscoveryEntry) -> Unit,
    onPlayDiscoveryMix: (DiscoveryMix) -> Unit,
    onBinDiscoveryEntry: (DiscoveryEntry) -> Unit,
    onAddDiscoveryToPlaylist: (DiscoveryEntry) -> Unit,
    onUpgradeDiscoveryEntry: (DiscoveryEntry) -> Unit,
    onSkipDiscoveryEntry: (DiscoveryEntry) -> Unit,
    onHideDiscoveryArtist: (DiscoveryEntry) -> Unit,
    onOpenDiscoverySource: (DiscoveryEntry) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val likedTitle = stringResource(R.string.pm_liked_songs)
    val localTitle = stringResource(R.string.pm_home_local_files)
    val shortcuts = buildList {
        add(
            HomeShortcut(
                title = likedTitle,
                cover = null,
                icon = Icons.Rounded.Favorite,
                colors = listOf(Color(0xFF4A39D4), Color(0xFF9F7BFF)),
                onClick = onOpenFavorites
            )
        )
        add(
            HomeShortcut(
                title = localTitle,
                cover = null,
                icon = Icons.Rounded.Folder,
                colors = listOf(Color(0xFF1F5D50), Color(0xFF3DDC97)),
                onClick = onOpenLibrary
            )
        )
        playlists.take(6).forEach { playlist ->
            add(
                HomeShortcut(
                    title = playlist.name,
                    cover = playlist.coverUrl,
                    icon = Icons.Rounded.QueueMusic,
                    colors = TileStyle.playlistColors(playlist.id),
                    onClick = { onOpenPlaylist(playlist.id) }
                )
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    ServiceChip(
                        label = stringResource(R.string.pm_action_all),
                        selected = true,
                        onClick = { onOpenSearch(0) }
                    )
                }
                items(services) { service ->
                    ServiceChip(
                        label = service.shortName,
                        selected = false,
                        onClick = { onOpenSearch(service.id) }
                    )
                }
            }
            IconButton(
                onClick = onOpenCommand,
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.pm_command_title),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = discoveryRefreshing,
            onRefresh = onRefreshDiscovery,
            modifier = Modifier.fillMaxSize()
        ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shortcuts.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { shortcut ->
                                ShortcutTile(shortcut, Modifier.weight(1f))
                            }
                            if (row.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            item {
                DiscoverySection(
                    feed = discovery,
                    refreshing = discoveryRefreshing,
                    onRefresh = onRefreshDiscovery,
                    onPlayEntry = onPlayDiscoveryEntry,
                    onPlayMix = onPlayDiscoveryMix,
                    onBinEntry = onBinDiscoveryEntry,
                    onAddToPlaylist = onAddDiscoveryToPlaylist,
                    onUpgradeEntry = onUpgradeDiscoveryEntry,
                    onSkipEntry = onSkipDiscoveryEntry,
                    onHideArtist = onHideDiscoveryArtist,
                    onOpenSource = onOpenDiscoverySource
                )
            }

            if (recentlyPlayed.isNotEmpty()) {
                item {
                    HomeSectionTitle(stringResource(R.string.pm_home_recent_played))
                }
                item {
                    TrackRail(recentlyPlayed, onPlayTrack)
                }
            }

            if (recentlyAdded.isNotEmpty()) {
                item {
                    HomeSectionTitle(stringResource(R.string.pm_home_recent_added))
                }
                item {
                    TrackRail(recentlyAdded, onPlayTrack)
                }
            }
        }
        }
    }
}

@Composable
private fun HomeSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun ShortcutTile(shortcut: HomeShortcut, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = modifier
            .height(64.dp)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .clickable { shortcut.onClick() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(shape),
            contentAlignment = Alignment.Center
        ) {
            if (shortcut.cover != null) {
                Artwork(
                    source = shortcut.cover,
                    modifier = Modifier.fillMaxSize(),
                    shape = shape,
                    size = 64.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(shortcut.colors)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = shortcut.icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
        Text(
            text = shortcut.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp)
        )
    }
}

@Composable
private fun TrackRail(tracks: List<TrackEntity>, onPlay: (TrackEntity) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(tracks.take(12)) { track ->
            Column(
                modifier = Modifier
                    .width(148.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onPlay(track) }
            ) {
                Artwork(
                    source = track.artworkUri ?: track.thumbnailUrl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp),
                    shape = RoundedCornerShape(4.dp),
                    size = 250.dp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist.ifBlank {
                        stringResource(R.string.pm_unknown_artist)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
