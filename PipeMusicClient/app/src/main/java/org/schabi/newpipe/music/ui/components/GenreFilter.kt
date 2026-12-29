package org.schabi.newpipe.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.data.db.TrackEntity
import java.util.Locale

/**
 * Genres available inside one listing. Only genres attached to the supplied tracks are returned,
 * so a playlist or artist page never offers an unrelated global genre. Genres are ordered by how
 * often their songs in this listing have been played (most first), then alphabetically.
 */
internal fun genresInTracks(
    tracks: List<TrackEntity>,
    genresByTrack: Map<Long, List<String>>
): List<String> {
    val unique = LinkedHashMap<String, String>()
    val playsByGenre = HashMap<String, Long>()
    tracks.forEach { track ->
        val plays = track.playCount.coerceAtLeast(0).toLong()
        val seenOnTrack = HashSet<String>()
        genresByTrack[track.id].orEmpty().forEach { raw ->
            val name = raw.trim()
            if (name.isNotEmpty()) {
                val key = name.lowercase(Locale.ROOT)
                if (seenOnTrack.add(key)) {
                    unique.putIfAbsent(key, name)
                    playsByGenre[key] = (playsByGenre[key] ?: 0L) + plays
                }
            }
        }
    }
    return unique.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, String>> { playsByGenre[it.key] ?: 0L }
                .thenBy { it.value.lowercase(Locale.ROOT) }
        )
        .map { it.value }
}

/** The selected genre if it still exists in [availableGenres], otherwise null. */
internal fun resolveGenreFilter(
    availableGenres: List<String>,
    selectedGenre: String?
): String? = selectedGenre?.let { selected ->
    availableGenres.firstOrNull { it.equals(selected, ignoreCase = true) }
}

internal fun filterTracksByGenre(
    tracks: List<TrackEntity>,
    genresByTrack: Map<Long, List<String>>,
    genre: String?
): List<TrackEntity> {
    if (genre == null) {
        return tracks
    }
    return tracks.filter { track ->
        genresByTrack[track.id].orEmpty().any { it.equals(genre, ignoreCase = true) }
    }
}

/**
 * A single-select genre row for a song listing. The options are exactly the genres present in the
 * passed listing; when there are none, the row says so instead of offering global genres.
 */
@Composable
fun GenreFilterRow(
    availableGenres: List<String>,
    selectedGenre: String?,
    onSelectGenre: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    if (availableGenres.isEmpty()) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Label,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.pm_genre_filter_empty),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
        }
        return
    }
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "all") {
            GenrePill(
                label = stringResource(R.string.pm_genre_filter_all),
                selected = selectedGenre == null,
                onClick = { onSelectGenre(null) }
            )
        }
        items(availableGenres, key = { it.lowercase(Locale.ROOT) }) { genre ->
            val selected = genre.equals(selectedGenre, ignoreCase = true)
            GenrePill(
                label = genre,
                selected = selected,
                onClick = { onSelectGenre(if (selected) null else genre) }
            )
        }
    }
}

@Composable
private fun GenrePill(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}
