package org.schabi.newpipe.music.enrichment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekPreFilterTest {

    @Test
    fun `obvious noise markers are stripped locally`() {
        assertEquals(
            "Song",
            DeepSeekPreFilter.stripNoise("Song (Official Video) [HD]")
        )
        assertEquals(
            "Song",
            DeepSeekPreFilter.stripNoise("Song (Official Audio)")
        )
        assertEquals(
            "Song",
            DeepSeekPreFilter.stripNoise("Song (Lyrics)")
        )
        assertEquals(
            "Song",
            DeepSeekPreFilter.stripNoise("Song (Remastered)")
        )
        assertEquals(
            "Artist",
            DeepSeekPreFilter.stripNoise("Artist - Topic")
        )
        assertEquals(
            "Artist",
            DeepSeekPreFilter.stripNoise("ArtistVEVO")
        )
        assertEquals(
            "Real Song",
            DeepSeekPreFilter.stripNoise("Real Song (Official Video) [Lyrics] (Remastered)")
        )
    }

    @Test
    fun `noise detection catches the listed markers`() {
        assertTrue(DeepSeekPreFilter.hasNoise("Song [Official Video]"))
        assertTrue(DeepSeekPreFilter.hasNoise("Song Official Video"))
        assertTrue(DeepSeekPreFilter.hasNoise("Artist - Topic"))
        assertTrue(DeepSeekPreFilter.hasNoise("ArtistVEVO"))
        assertFalse(DeepSeekPreFilter.hasNoise("Artist - Real Song"))
    }

    @Test
    fun `a title made only of noise is never emptied`() {
        assertEquals(
            "Official Video",
            DeepSeekPreFilter.stripNoise("Official Video")
        )
        assertEquals(
            "Song",
            DeepSeekPreFilter.stripNoise("Song")
        )
    }
}
