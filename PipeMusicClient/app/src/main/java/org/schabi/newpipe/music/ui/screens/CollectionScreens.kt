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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.AlbumSummary
import org.schabi.newpipe.music.data.library.ArtistDetail
import org.schabi.newpipe.music.data.library.ArtistSummary
import org.schabi.newpipe.music.data.library.GenreDetail
import org.schabi.newpipe.music.data.library.allTracks
import org.schabi.newpipe.music.playback.PlayerUiState
import org.schabi.newpipe.music.ui.components.Artwork
import org.schabi.newpipe.music.ui.components.EmptyState
import org.schabi.newpipe.music.ui.components.GenreFilterRow
import org.schabi.newpipe.music.ui.components.SectionTitle
import org.schabi.newpipe.music.ui.components.SongRow
import org.schabi.newpipe.music.ui.components.filterTracksByGenre
import org.schabi.newpipe.music.ui.components.genresInTracks
import org.schabi.newpipe.music.ui.components.resolveGenreFilter
import org.schabi.newpipe.music.ui.formatTotalDuration

@Composable
fun ArtistDetailScreen(
    detail: ArtistDetail?,
    player: PlayerUiState,
    onBack: () -> Unit,
    onPlayAll: (List<TrackEntity>) -> Unit,
    onShuffle: (List<TrackEntity>) -> Unit,
    onPlayTrack: (List<TrackEntity>, Int) -> Unit,
    onTrackMore: (TrackEntity) -> Unit,
    genresByTrack: Map<Long, List<String>> = emptyMap(),
    onOpenAlbum: (AlbumSummary) -> Unit = {}
) {
    val context = LocalContext.current
    var genreFilter by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        CollectionTopBar(
            label = stringResource(R.string.pm_artist_label),
            onBack = onBack
        )
        if (detail == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            val songs = detail.allTracks
            val baseTracks = songs.map { it.track }
            val availableGenres = remember(baseTracks, genresByTrack) {
                genresInTracks(baseTracks, genresByTrack)
            }
            val selectedGenre = resolveGenreFilter(availableGenres, genreFilter)
            val tracks = remember(baseTracks, genresByTrack, selectedGenre) {
                filterTracksByGenre(baseTracks, genresByTrack, selectedGenre)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 4.dp,
                        bottom = 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        CollectionHeader(
                            title = detail.artist.name,
                            subtitle = stringResource(
                                R.string.pm_playlist_summary,
                                baseTracks.size,
                                formatTotalDuration(context, baseTracks.sumOf { it.durationMs })
                            ),
                            icon = Icons.Rounded.Person,
                            enabled = tracks.isNotEmpty(),
                            onPlayAll = { onPlayAll(tracks) },
                            onShuffle = { onShuffle(tracks) }
                        )
                    }
                    item {
                        GenreFilterRow(
                            availableGenres = availableGenres,
                            selectedGenre = selectedGenre,
                            onSelectGenre = { genreFilter = it },
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    if (detail.albums.isNotEmpty()) {
                        item {
                            SectionTitle(
                                title = stringResource(R.string.pm_albums_title),
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                        item { AlbumStrip(detail.albums, onOpenAlbum) }
                    }
                    item {
                        SectionTitle(
                            title = stringResource(R.string.pm_library_stat_songs),
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                    if (tracks.isEmpty()) {
                        item {
                            EmptyState(
                                title = stringResource(R.string.pm_artist_no_songs_title),
                                description = stringResource(R.string.pm_artist_no_songs_desc),
                                icon = Icons.Rounded.Person
                            )
                        }
                    } else {
                        itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                            SongRow(
                                track = track,
                                isCurrent = player.current?.id == track.id,
                                isPlaying = player.isPlaying,
                                onClick = { onPlayTrack(tracks, index) },
                                onMore = { onTrackMore(track) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GenreDetailScreen(
    detail: GenreDetail?,
    player: PlayerUiState,
    onBack: () -> Unit,
    onOpenArtist: (Long) -> Unit,
    onPlayAll: (List<TrackEntity>) -> Unit,
    onShuffle: (List<TrackEntity>) -> Unit,
    onPlayTrack: (List<TrackEntity>, Int) -> Unit,
    onTrackMore: (TrackEntity) -> Unit,
    genresByTrack: Map<Long, List<String>> = emptyMap()
) {
    val context = LocalContext.current
    var genreFilter by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        CollectionTopBar(
            label = stringResource(R.string.pm_genre_label),
            onBack = onBack
        )
        if (detail == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            val baseTracks = detail.tracks.map { it.track }
            val availableGenres = remember(baseTracks, genresByTrack) {
                genresInTracks(baseTracks, genresByTrack)
            }
            val selectedGenre = resolveGenreFilter(availableGenres, genreFilter)
            val tracks = remember(baseTracks, genresByTrack, selectedGenre) {
                filterTracksByGenre(baseTracks, genresByTrack, selectedGenre)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 4.dp,
                        bottom = 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        CollectionHeader(
                            title = detail.genre.name,
                            subtitle = stringResource(
                                R.string.pm_playlist_summary,
                                baseTracks.size,
                                formatTotalDuration(context, baseTracks.sumOf { it.durationMs })
                            ),
                            icon = Icons.Rounded.MusicNote,
                            enabled = tracks.isNotEmpty(),
                            onPlayAll = { onPlayAll(tracks) },
                            onShuffle = { onShuffle(tracks) }
                        )
                    }
                    item {
                        GenreFilterRow(
                            availableGenres = availableGenres,
                            selectedGenre = selectedGenre,
                            onSelectGenre = { genreFilter = it },
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    if (detail.topArtists.isNotEmpty()) {
                        item {
                            SectionTitle(
                                title = stringResource(R.string.pm_genre_top_artists),
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                        item { TopArtistStrip(detail.topArtists, onOpenArtist) }
                    }
                    if (detail.albums.isNotEmpty()) {
                        item {
                            SectionTitle(
                                title = stringResource(R.string.pm_albums_title),
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                        item { AlbumStrip(detail.albums) }
                    }
                    item {
                        SectionTitle(
                            title = stringResource(R.string.pm_library_stat_songs),
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                    if (tracks.isEmpty()) {
                        item {
                            EmptyState(
                                title = stringResource(R.string.pm_genre_no_songs_title),
                                description = stringResource(R.string.pm_genre_no_songs_desc),
                                icon = Icons.Rounded.MusicNote
                            )
                        }
                    } else {
                        itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                            SongRow(
                                track = track,
                                isCurrent = player.current?.id == track.id,
                                isPlaying = player.isPlaying,
                                onClick = { onPlayTrack(tracks, index) },
                                onMore = { onTrackMore(track) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CollectionTopBar(label: String, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 16.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.pm_action_back),
                tint = colors.onSurface
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CollectionHeader(
    title: String,
    subtitle: String,
    icon: ImageVector,
    enabled: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(206.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(colors.primary, colors.tertiary)))
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.14f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 12.dp)
                .size(154.dp)
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(20.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.78f)
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onPlayAll,
                    enabled = enabled,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.pm_action_play_all))
                }
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onShuffle,
                    enabled = enabled,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = stringResource(R.string.pm_action_shuffle),
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumStrip(
    albums: List<AlbumSummary>,
    onOpenAlbum: ((AlbumSummary) -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.albumId }) { album ->
            Column(
                modifier = Modifier
                    .width(124.dp)
                    .then(
                        if (onOpenAlbum != null) {
                            Modifier.clickable { onOpenAlbum(album) }
                        } else {
                            Modifier
                        }
                    )
            ) {
                Artwork(
                    source = album.artworkUri,
                    size = 124.dp,
                    modifier = Modifier.size(124.dp),
                    shape = RoundedCornerShape(16.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val details = listOfNotNull(
                    album.year?.toString(),
                    stringResource(R.string.pm_tracks_count, album.trackCount)
                ).joinToString(" · ")
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TopArtistStrip(artists: List<ArtistSummary>, onOpenArtist: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(artists, key = { it.artistId }) { artist ->
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHigh)
                    .clickable { onOpenArtist(artist.artistId) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
