package org.schabi.newpipe.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.download.DownloadLengthFilter
import org.schabi.newpipe.music.playback.PlayerUiState
import org.schabi.newpipe.music.ui.components.DownloadLengthDialog
import org.schabi.newpipe.music.ui.components.EmptyState
import org.schabi.newpipe.music.ui.components.GenreFilterRow
import org.schabi.newpipe.music.ui.components.SongRow
import org.schabi.newpipe.music.ui.components.filterTracksByGenre
import org.schabi.newpipe.music.ui.components.genresInTracks
import org.schabi.newpipe.music.ui.components.resolveGenreFilter
import org.schabi.newpipe.music.ui.formatTotalDuration

/**
 * Scrollable list of the user's liked songs. Opened by tapping a Liked Songs tile or row (the
 * play/shuffle icons on those rows still start playback directly). Tracks are removed from the
 * list through the heart action in a song's menu.
 */
@Composable
fun FavoritesScreen(
    tracks: List<TrackEntity>,
    player: PlayerUiState,
    onBack: () -> Unit,
    onPlayAll: (List<TrackEntity>) -> Unit,
    onShuffle: (List<TrackEntity>) -> Unit,
    onPlayTrack: (List<TrackEntity>, Int) -> Unit,
    onTrackMore: (TrackEntity) -> Unit,
    onDownloadAll: (List<TrackEntity>) -> Unit,
    genresByTrack: Map<Long, List<String>> = emptyMap()
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var downloadLengthDialog by remember { mutableStateOf(false) }
    var genreFilter by remember { mutableStateOf<String?>(null) }
    val availableGenres = remember(tracks, genresByTrack) {
        genresInTracks(tracks, genresByTrack)
    }
    val selectedGenre = resolveGenreFilter(availableGenres, genreFilter)
    val visibleTracks = remember(tracks, genresByTrack, selectedGenre) {
        filterTracksByGenre(tracks, genresByTrack, selectedGenre)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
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
                text = stringResource(R.string.pm_liked_songs),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(206.dp)
                        .clip(RoundedCornerShape(30.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF4A39D4), Color(0xFF9F7BFF))
                            )
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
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
                            text = stringResource(R.string.pm_liked_songs),
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(
                                R.string.pm_playlist_summary,
                                tracks.size,
                                formatTotalDuration(context, tracks.sumOf { it.durationMs })
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.75f)
                        )
                        Spacer(Modifier.height(12.dp))
                        Row {
                            Button(
                                onClick = { onPlayAll(visibleTracks) },
                                enabled = visibleTracks.isNotEmpty(),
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
                                onClick = { onShuffle(visibleTracks) },
                                enabled = visibleTracks.isNotEmpty(),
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
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                onClick = {
                                    if (visibleTracks.size > 1 &&
                                        visibleTracks.any { it.durationMs > 0 }
                                    ) {
                                        downloadLengthDialog = true
                                    } else {
                                        onDownloadAll(visibleTracks)
                                    }
                                },
                                enabled = visibleTracks.isNotEmpty(),
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.18f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = stringResource(
                                        R.string.pm_action_download_all
                                    ),
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }

            if (tracks.isNotEmpty()) {
                item {
                    GenreFilterRow(
                        availableGenres = availableGenres,
                        selectedGenre = selectedGenre,
                        onSelectGenre = { genreFilter = it }
                    )
                }
            }
            if (visibleTracks.isEmpty()) {
                item {
                    EmptyState(
                        title = stringResource(R.string.pm_liked_songs_empty_title),
                        description = stringResource(R.string.pm_liked_songs_empty_desc),
                        icon = Icons.Rounded.Favorite
                    )
                }
            } else {
                itemsIndexed(visibleTracks, key = { _, track -> track.id }) { index, track ->
                    SongRow(
                        track = track,
                        isCurrent = player.current?.id == track.id,
                        isPlaying = player.isPlaying,
                        onClick = { onPlayTrack(visibleTracks, index) },
                        onMore = { onTrackMore(track) }
                    )
                }
            }
        }
    }

    if (downloadLengthDialog) {
        DownloadLengthDialog(
            durationsMs = visibleTracks.map { it.durationMs },
            onDismiss = { downloadLengthDialog = false },
            onConfirm = { limitMs ->
                downloadLengthDialog = false
                onDownloadAll(
                    DownloadLengthFilter.filter(visibleTracks, limitMs) { it.durationMs }
                )
            }
        )
    }
}
