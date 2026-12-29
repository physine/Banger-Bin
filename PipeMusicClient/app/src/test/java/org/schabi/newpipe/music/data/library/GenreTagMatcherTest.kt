package org.schabi.newpipe.music.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenreTagMatcherTest {

    @Test
    fun mapsHipHopAndRapTagsToTheSameCanonicalGenre() {
        assertEquals(
            listOf("Hip-Hop"),
            GenreTagMatcher.fromTags(listOf("Hip-Hop", "rap", "slowed + reverb", "KyngMash"))
        )
    }

    @Test
    fun recognizesCompoundTagsWithoutLeakingTheirParts() {
        assertEquals(listOf("R&B", "Soul"), GenreTagMatcher.fromTags(listOf("R&B/Soul")))
        assertEquals(listOf("K-Pop"), GenreTagMatcher.fromTags(listOf("K-Pop")))
        assertEquals(listOf("Drum & Bass"), GenreTagMatcher.fromTags(listOf("Drum & Bass")))
    }

    @Test
    fun doesNotMatchGenreWordsInsideUnrelatedWords() {
        assertTrue(GenreTagMatcher.fromTags(listOf("popular music", "rapper bio")).isEmpty())
        assertFalse(GenreTagMatcher.fromTags(listOf("popular music")).contains("Pop"))
    }

    @Test
    fun capsTheNumberOfGenresFromOneTrack() {
        val genres = GenreTagMatcher.fromTags(listOf("rock pop jazz blues metal techno"))
        assertEquals(4, genres.size)
        assertEquals(genres.size, genres.distinct().size)
    }
}
