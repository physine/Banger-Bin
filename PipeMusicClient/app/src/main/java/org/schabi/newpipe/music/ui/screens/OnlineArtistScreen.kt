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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.commands.ArtistCatalogProfile
import org.schabi.newpipe.music.commands.CommandAlbum
import org.schabi.newpipe.music.commands.CommandArtistTrack
import org.schabi.newpipe.music.ui.components.Artwork
import org.schabi.newpipe.music.ui.components.EmptyState
import org.schabi.newpipe.music.ui.components.SectionTitle
import org.schabi.newpipe.music.ui.formatDuration
import java.util.Locale

/**
 * Artist page opened by tapping the artist name in the full player. Local library artists use the
 * existing artist detail screen; this page handles the online catalog fallback (albums and top
 * songs) and is also the loading/error screen while that lookup runs.
 */
@Composable
fun OnlineArtistScreen(
    artistName: String,
    profile: ArtistCatalogProfile?,
    loading: Boolean,
    onBack: () -> Unit,
    onPlaySongs: (List<CommandArtistTrack>, Int) -> Unit,
    onOpenAlbum: (CommandAlbum) -> Unit,
    onDownloadSong: (CommandArtistTrack) -> Unit,
    onDownloadAlbum: (CommandAlbum) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        CollectionTopBar(
            label = stringResource(R.string.pm_artist_label),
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

            profile == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        title = stringResource(R.string.pm_artist_unavailable_title),
                        description = stringResource(R.string.pm_artist_unavailable_desc),
                        icon = Icons.Rounded.Person
                    )
                }
            }

            profile.albums.isEmpty() && profile.topTracks.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        title = stringResource(R.string.pm_artist_no_online_title),
                        description = stringResource(R.string.pm_artist_no_online_desc),
                        icon = Icons.Rounded.Person
                    )
                }
            }

            else -> {
                val displayName = profile.artist.name.ifBlank { artistName }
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Artwork(
                                source = profile.artist.imageUrl,
                                size = 96.dp,
                                modifier = Modifier.size(96.dp),
                                shape = CircleShape
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = stringResource(
                                        R.string.pm_artist_profile_summary,
                                        profile.albums.size,
                                        profile.topTracks.size
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (profile.albums.isNotEmpty()) {
                        item {
                            SectionTitle(
                                title = stringResource(R.string.pm_albums_title),
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(profile.albums, key = { it.id }) { album ->
                                    Column(
                                        modifier = Modifier
                                            .width(132.dp)
                                            .clickable { onOpenAlbum(album) }
                                    ) {
                                        Artwork(
                                            source = album.artworkUrl,
                                            size = 132.dp,
                                            modifier = Modifier.size(132.dp),
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = album.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val meta = albumMeta(album)
                                        if (meta.isNotBlank()) {
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDownloadAlbum(album) },
                                            modifier = Modifier
                                                .size(34.dp)
                                                .align(Alignment.End)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = stringResource(
                                                    R.string.pm_action_download_album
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

                    if (profile.topTracks.isNotEmpty()) {
                        item {
                            SectionTitle(
                                title = stringResource(R.string.pm_artist_top_songs),
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                        itemsIndexed(
                            profile.topTracks,
                            key = { index, track -> "$index|${track.title}|${track.artist}" }
                        ) { index, track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPlaySongs(profile.topTracks, index) }
                                    .padding(vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Artwork(
                                    source = track.artworkUrl,
                                    size = 48.dp,
                                    modifier = Modifier.size(48.dp),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subtitle = listOfNotNull(
                                        track.albumTitle?.takeIf { it.isNotBlank() },
                                        track.artist.takeIf {
                                            it.isNotBlank() && !it.equals(displayName, true)
                                        }
                                    ).joinToString(" · ")
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (track.durationMs > 0L) {
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = formatDuration(track.durationMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onDownloadSong(track) },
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

private fun albumMeta(album: CommandAlbum): String {
    val year = album.releaseDate
        ?.trim()
        ?.take(4)
        ?.takeIf { it.length == 4 && it.all(Char::isDigit) }
    val type = album.recordType
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { raw ->
            when (raw.lowercase(Locale.ROOT)) {
                "ep" -> "EP"
                "single" -> "Single"
                else -> "Album"
            }
        }
    return listOfNotNull(
        year,
        type,
        album.trackCount?.let { "$it tracks" }
    ).joinToString(" · ")
}
