package org.schabi.newpipe.music.data.library

import org.junit.Assert.assertEquals
import org.junit.Test
import org.schabi.newpipe.music.data.db.GenreWithCountRow

class GenreOrderingTest {

    private fun genre(id: Long, name: String, plays: Long) = GenreWithCountRow(
        genreId = id,
        name = name,
        colorHex = null,
        trackCount = 1,
        totalDurationMs = 180_000L,
        playCount = plays
    )

    @Test
    fun `most listened genres come first`() {
        val sorted = sortGenresByListening(
            listOf(
                genre(1, "Rock", 5),
                genre(2, "Jazz", 20),
                genre(3, "Hip-Hop", 12)
            )
        )
        assertEquals(listOf("Jazz", "Hip-Hop", "Rock"), sorted.map { it.name })
    }

    @Test
    fun `equal listening counts fall back to name and zero counts stay at the end`() {
        val sorted = sortGenresByListening(
            listOf(
                genre(1, "Rock", 0),
                genre(2, "Jazz", 4),
                genre(3, "Ambient", 4),
                genre(4, "Blues", 0)
            )
        )
        assertEquals(
            listOf("Ambient", "Jazz", "Blues", "Rock"),
            sorted.map { it.name }
        )
    }
}
