package org.schabi.newpipe.music.ui.screens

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.schabi.newpipe.R
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.commands.CommandAlbum
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.AlbumSummary
import org.schabi.newpipe.music.playback.PlayerUiState
import org.schabi.newpipe.music.ui.components.Artwork
import org.schabi.newpipe.music.ui.components.EmptyState
import org.schabi.newpipe.music.ui.formatDuration

/** Where an album page was opened from: the online artist catalog or the local library. */
sealed interface AlbumPageSource {
    data class Online(val album: CommandAlbum) : AlbumPageSource
    data class Local(val album: AlbumSummary, val artist: String) : AlbumPageSource
}

private data class AlbumPageRow(
    val title: String,
    val artist: String,
    val durationMs: Long
)

/**
 * Album page with its track list. Online albums load tracks from Deezer metadata and resolve a
 * track through the normal search/playback pipeline when tapped; local albums use Room tracks
 * directly. The page owns its loading state because it is only opened by a tap in an artist page.
 */
@Composable
fun AlbumDetailScreen(
    source: AlbumPageSource,
    player: PlayerUiState,
    onBack: () -> Unit,
    onPlayLocalTrack: (List<TrackEntity>, Int) -> Unit,
    onPlayOnlineTracks: (titles: List<String>, startIndex: Int, artist: String) -> Unit,
    onDownloadOnlineTrack: (artist: String, title: String) -> Unit,
    onDownloadOnlineAlbum: (artist: String, albumTitle: String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val initialTitle = when (source) {
        is AlbumPageSource.Online -> source.album.title
        is AlbumPageSource.Local -> source.album.title
    }
    val initialArtist = when (source) {
        is AlbumPageSource.Online -> source.album.artist
        is AlbumPageSource.Local -> source.artist
    }
    val initialYear = when (source) {
        is AlbumPageSource.Online -> source.album.releaseDate
            ?.trim()
            ?.take(4)
            ?.takeIf { it.length == 4 && it.all(Char::isDigit) }
            ?.toIntOrNull()
        is AlbumPageSource.Local -> source.album.year
    }
    val initialArtwork = when (source) {
        is AlbumPageSource.Online -> source.album.artworkUrl
        is AlbumPageSource.Local -> source.album.artworkUri
    }
    var title by remember(source) { mutableStateOf(initialTitle) }
    var artist by remember(source) { mutableStateOf(initialArtist) }
    var year by remember(source) { mutableStateOf(initialYear) }
    var artworkUrl by remember(source) { mutableStateOf(initialArtwork) }
    var rows by remember(source) { mutableStateOf(emptyList<AlbumPageRow>()) }
    var localTracks by remember(source) { mutableStateOf(emptyList<TrackEntity>()) }
    var loading by remember(source) { mutableStateOf(true) }
    var failed by remember(source) { mutableStateOf(false) }

    LaunchedEffect(source) {
        loading = true
        failed = false
        when (source) {
            is AlbumPageSource.Online -> {
                val tracks = try {
                    MusicGraph.albumCatalog.albumTracks(source.album.id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    null
                }
                if (tracks == null) {
                    failed = true
                } else {
                    rows = tracks.map { track ->
                        AlbumPageRow(
                            title = track.title,
                            artist = track.artist.ifBlank { source.album.artist },
                            durationMs = track.durationMs
                        )
                    }
                }
            }

            is AlbumPageSource.Local -> {
                val detail = try {
                    MusicGraph.library.albumDetail(source.album.albumId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    null
                }
                if (detail == null) {
                    failed = true
                } else {
                    title = detail.title.ifBlank { title }
                    artist = detail.artist.ifBlank { artist }
                    year = detail.year ?: year
                    artworkUrl = detail.artworkUri ?: artworkUrl
                    localTracks = detail.tracks.map { it.track }
                    rows = detail.tracks.map { song ->
                        AlbumPageRow(
                            title = song.track.title,
                            artist = song.track.artist,
                            durationMs = song.track.durationMs
                        )
                    }
                }
            }
        }
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        CollectionTopBar(
            label = stringResource(R.string.pm_album_label),
            onBack = onBack
        )
        when {
            loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            failed -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        title = stringResource(R.string.pm_album_unavailable_title),
                        description = stringResource(R.string.pm_album_unavailable_desc),
                        icon = Icons.Rounded.MusicNote
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 4.dp,
                        bottom = 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Artwork(
                                source = artworkUrl,
                                size = 132.dp,
                                modifier = Modifier.size(132.dp),
                                shape = RoundedCornerShape(18.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (artist.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = artist,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val meta = listOfNotNull(
                                    year?.toString(),
                                    if (rows.isNotEmpty()) {
                                        stringResource(R.string.pm_tracks_short, rows.size)
                                    } else {
                                        null
                                    }
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                if (source is AlbumPageSource.Online) {
                                    Spacer(Modifier.height(6.dp))
                                    val albumArtist = artist.ifBlank { source.album.artist }
                                    FilledTonalButton(
                                        onClick = {
                                            onDownloadOnlineAlbum(albumArtist, title)
                                        },
                                        contentPadding = PaddingValues(
                                            horizontal = 12.dp,
                                            vertical = 4.dp
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(
                                                R.string.pm_action_download_album
                                            ),
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (rows.isEmpty()) {
                        item {
                            EmptyState(
                                title = stringResource(R.string.pm_album_empty_title),
                                description = stringResource(R.string.pm_album_empty_desc),
                                icon = Icons.Rounded.MusicNote
                            )
                        }
                    } else {
                        itemsIndexed(
                            rows,
                            key = { index, row -> "$index|${row.title}|${row.artist}" }
                        ) { index, row ->
                            val current = source is AlbumPageSource.Local &&
                                localTracks.getOrNull(index)?.id == player.current?.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (source is AlbumPageSource.Local) {
                                            if (localTracks.isNotEmpty()) {
                                                onPlayLocalTrack(localTracks, index)
                                            }
                                        } else {
                                            val albumArtist = artist.ifBlank {
                                                (source as AlbumPageSource.Online).album.artist
                                            }
                                            onPlayOnlineTracks(
                                                rows.map { it.title },
                                                index,
                                                albumArtist
                                            )
                                        }
                                    }
                                    .padding(vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = if (current) colors.primary else colors.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = row.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (current) colors.primary else colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (row.artist.isNotBlank() &&
                                        !row.artist.equals(artist, ignoreCase = true)
                                    ) {
                                        Text(
                                            text = row.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (row.durationMs > 0L) {
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = formatDuration(row.durationMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                if (source is AlbumPageSource.Online) {
                                    val albumArtist = artist.ifBlank { source.album.artist }
                                    IconButton(
                                        onClick = {
                                            onDownloadOnlineTrack(albumArtist, row.title)
                                        },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = stringResource(
                                                R.string.pm_action_download
                                            ),
                                            tint = colors.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
