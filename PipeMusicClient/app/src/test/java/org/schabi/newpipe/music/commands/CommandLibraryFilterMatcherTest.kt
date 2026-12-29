package org.schabi.newpipe.music.commands

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackEntity

class CommandLibraryFilterMatcherTest {

    private fun track(
        id: Long,
        title: String = "Song",
        artist: String = "Artist",
        type: Int = TRACK_TYPE_STREAM,
        downloadState: Int = 0,
        updatedAt: Long = 0,
        lastPlayedAt: Long = 0,
        favorite: Boolean = false,
        mimeType: String? = null,
        mediaUri: String? = null,
        bitrateBps: Int = 0
    ) = TrackEntity(
        id = id,
        identity = "identity-$id",
        type = type,
        title = title,
        artist = artist,
        album = "",
        durationMs = 180_000,
        downloadState = downloadState,
        updatedAt = updatedAt,
        lastPlayedAt = lastPlayedAt,
        isFavorite = favorite,
        mimeType = mimeType,
        mediaUri = mediaUri,
        bitrateBps = bitrateBps
    )

    @Test
    fun `lossless filter recognizes flac and downloaded lossless rows`() {
        val flac = track(1, type = TRACK_TYPE_LOCAL, mimeType = "audio/flac")
        val opus = track(2, downloadState = DOWNLOAD_COMPLETED, mimeType = "audio/ogg")
        val stream = track(3, mimeType = "audio/flac")

        assertTrue(CommandLibraryFilterMatcher.matches(flac, CommandLibraryFilter.Lossless, emptyList()))
        assertFalse(CommandLibraryFilterMatcher.matches(opus, CommandLibraryFilter.Lossless, emptyList()))
        assertFalse(CommandLibraryFilterMatcher.matches(stream, CommandLibraryFilter.Lossless, emptyList()))
        assertTrue(
            CommandLibraryFilterMatcher.matches(
                opus.copy(bitrateBps = 1_000_000),
                CommandLibraryFilter.Lossless,
                emptyList()
            )
        )
    }

    @Test
    fun `missing genre and liked filters`() {
        val track = track(1, favorite = true)
        assertTrue(
            CommandLibraryFilterMatcher.matches(track, CommandLibraryFilter.MissingGenre, emptyList())
        )
        assertFalse(
            CommandLibraryFilterMatcher.matches(track, CommandLibraryFilter.MissingGenre, listOf("Rock"))
        )
        assertTrue(
            CommandLibraryFilterMatcher.matches(track, CommandLibraryFilter.Liked, emptyList())
        )
    }

    @Test
    fun `downloaded within uses the configured window`() {
        val now = 1_000_000_000_000L
        val recent = track(
            1,
            downloadState = DOWNLOAD_COMPLETED,
            updatedAt = now - 2 * DAY_MS
        )
        val old = track(
            2,
            downloadState = DOWNLOAD_COMPLETED,
            updatedAt = now - 20 * DAY_MS
        )
        assertTrue(
            CommandLibraryFilterMatcher.matches(
                recent,
                CommandLibraryFilter.DownloadedWithin(7),
                emptyList(),
                now
            )
        )
        assertFalse(
            CommandLibraryFilterMatcher.matches(
                old,
                CommandLibraryFilter.DownloadedWithin(7),
                emptyList(),
                now
            )
        )
    }

    @Test
    fun `artists not played checks the most recent play of the whole artist`() {
        val now = 1_000_000_000_000L
        val oldPlayed = track(1, artist = "Old Artist", lastPlayedAt = now - 100 * DAY_MS)
        val oldArtistOther = track(2, artist = "Old Artist", lastPlayedAt = now - 95 * DAY_MS)
        val recentArtist = track(3, artist = "Recent Artist", lastPlayedAt = now - 10 * DAY_MS)
        val never = track(4, artist = "Never Played", lastPlayedAt = 0)
        val ids = CommandLibraryFilterMatcher.artistsNotPlayedTrackIds(
            listOf(oldPlayed, oldArtistOther, recentArtist, never),
            days = 90,
            now = now
        )
        assertTrue(1L in ids)
        assertTrue(2L in ids)
        assertFalse(3L in ids)
        assertTrue(4L in ids)
    }

    @Test
    fun `text filter matches title artist or album`() {
        val track = track(1, title = "Time Flies", artist = "Drake")
        assertTrue(
            CommandLibraryFilterMatcher.matches(
                track,
                CommandLibraryFilter.Text("flies"),
                emptyList()
            )
        )
        assertFalse(
            CommandLibraryFilterMatcher.matches(
                track,
                CommandLibraryFilter.Text("rock"),
                emptyList()
            )
        )
    }

    private companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}
