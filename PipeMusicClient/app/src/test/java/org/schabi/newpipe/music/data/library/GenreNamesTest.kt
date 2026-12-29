package org.schabi.newpipe.music.data.library

import org.junit.Assert.assertEquals
import org.junit.Test

class GenreNamesTest {

    @Test
    fun parsesCommaSemicolonPipeAndNewlineSeparators() {
        assertEquals(
            listOf("Hip-Hop", "R&B", "Rock", "Soul"),
            GenreNames.parse("Hip-Hop, R&B; Rock | Soul")
        )
    }

    @Test
    fun keepsSlashesInsideASingleGenreTag() {
        assertEquals(listOf("Hip-Hop/Rap"), GenreNames.parse("Hip-Hop/Rap"))
    }

    @Test
    fun trimsCollapsesWhitespaceAndDeduplicatesCaseInsensitively() {
        assertEquals(
            listOf("Hip-Hop", "R&B"),
            GenreNames.clean(listOf("  Hip-Hop ", "HIP-HOP", "R&B", "r&b"))
        )
    }

    @Test
    fun ignoresBlankValuesAndCapsGenreCountAndLength() {
        assertEquals(emptyList<String>(), GenreNames.parse("  ; , "))
        val many = (1..12).map { "Genre $it" }
        assertEquals(8, GenreNames.parse(many.joinToString(",")).size)
        assertEquals(60, GenreNames.parse("x".repeat(80)).single().length)
    }
}
