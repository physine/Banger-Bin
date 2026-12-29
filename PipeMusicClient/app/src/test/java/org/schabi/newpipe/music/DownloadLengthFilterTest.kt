package org.schabi.newpipe.music

import org.junit.Assert.assertEquals
import org.junit.Test
import org.schabi.newpipe.music.download.DownloadLengthFilter

class DownloadLengthFilterTest {

    private data class Song(val id: Int, val durationMs: Long)

    private val songs = listOf(
        Song(1, 0L),
        Song(2, 60_000L),
        Song(3, 180_000L),
        Song(4, 600_000L)
    )

    @Test
    fun zeroAndNegativeLimitsKeepEverything() {
        assertEquals(songs, DownloadLengthFilter.filter(songs, 0L) { it.durationMs })
        assertEquals(songs, DownloadLengthFilter.filter(songs, -1L) { it.durationMs })
        assertEquals(0, DownloadLengthFilter.excludedCount(songs.map { it.durationMs }, 0L))
    }

    @Test
    fun limitExcludesLongerSongsButKeepsUnknownDurations() {
        val filtered = DownloadLengthFilter.filter(songs, 180_000L) { it.durationMs }

        assertEquals(listOf(1, 2, 3), filtered.map { it.id })
        assertEquals(1, DownloadLengthFilter.excludedCount(songs.map { it.durationMs }, 180_000L))
    }

    @Test
    fun longestDurationDrivesTheSliderRange() {
        assertEquals(600_000L, DownloadLengthFilter.longestDurationMs(songs.map { it.durationMs }))
        assertEquals(0L, DownloadLengthFilter.longestDurationMs(emptyList()))
        assertEquals(0L, DownloadLengthFilter.longestDurationMs(listOf(0L, 0L)))
    }

    @Test
    fun aLimitBelowEveryKnownSongStillLeavesUnknownDurations() {
        val filtered = DownloadLengthFilter.filter(songs, 1_000L) { it.durationMs }

        assertEquals(listOf(1), filtered.map { it.id })
        assertEquals(3, DownloadLengthFilter.excludedCount(songs.map { it.durationMs }, 1_000L))
    }
}
