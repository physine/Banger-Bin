package org.schabi.newpipe.music.commands

import org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.MetadataNormalizer
import java.util.Locale

/** Pure matching rules for FILTER_LIBRARY commands, reused by LibraryScreen. */
object CommandLibraryFilterMatcher {

    fun matches(
        track: TrackEntity,
        filter: CommandLibraryFilter,
        genres: List<String>,
        now: Long = System.currentTimeMillis()
    ): Boolean = when (filter) {
        is CommandLibraryFilter.Text -> {
            val needle = filter.query.lowercase(Locale.ROOT)
            needle.isBlank() ||
                track.title.lowercase(Locale.ROOT).contains(needle) ||
                track.artist.lowercase(Locale.ROOT).contains(needle) ||
                track.album.lowercase(Locale.ROOT).contains(needle)
        }
        CommandLibraryFilter.Lossless -> isLossless(track)
        CommandLibraryFilter.MissingGenre -> genres.none { it.isNotBlank() }
        CommandLibraryFilter.Liked -> track.isFavorite
        is CommandLibraryFilter.DownloadedWithin -> {
            if (track.downloadState != DOWNLOAD_COMPLETED) {
                false
            } else {
                val at = if (track.updatedAt > 0) track.updatedAt else track.addedAt
                at >= now - filter.days * DAY_MS
            }
        }
        is CommandLibraryFilter.ArtistsNotPlayed ->
            track.lastPlayedAt < now - filter.days * DAY_MS
    }

    /**
     * For "artists I haven't played in 3 months", a track only qualifies when its artist's most
     * recent play across the whole library is outside the window.
     */
    fun artistsNotPlayedTrackIds(
        tracks: List<TrackEntity>,
        days: Int,
        now: Long = System.currentTimeMillis()
    ): Set<Long> {
        val cutoff = now - days * DAY_MS
        val lastByArtist = HashMap<String, Long>()
        tracks.forEach { track ->
            val key = artistKey(track)
            val previous = lastByArtist[key] ?: 0L
            if (track.lastPlayedAt > previous) {
                lastByArtist[key] = track.lastPlayedAt
            }
        }
        return tracks.filter { track ->
            (lastByArtist[artistKey(track)] ?: 0L) < cutoff
        }.mapTo(HashSet()) { it.id }
    }

    fun isLossless(track: TrackEntity): Boolean {
        if (track.type != TRACK_TYPE_LOCAL && track.downloadState != DOWNLOAD_COMPLETED) {
            return false
        }
        val mime = track.mimeType.orEmpty().lowercase(Locale.ROOT)
        val uri = (track.mediaUri ?: track.sourceUri).orEmpty().lowercase(Locale.ROOT)
        if (mime.contains("flac") || mime.contains("wav") || mime.contains("aiff") ||
            mime.contains("alac") || uri.endsWith(".flac") || uri.endsWith(".wav") ||
            uri.endsWith(".aiff") || uri.endsWith(".aif") || uri.endsWith(".alac")
        ) {
            return true
        }
        return track.bitrateBps >= 900_000 && (
            track.type == TRACK_TYPE_LOCAL || track.downloadState == DOWNLOAD_COMPLETED
            )
    }

    private fun artistKey(track: TrackEntity): String =
        MetadataNormalizer.normalizeName(track.primaryArtistName ?: track.artist)

    private const val DAY_MS = 24L * 60L * 60L * 1000L
}
