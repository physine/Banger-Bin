package org.schabi.newpipe.music.enrichment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekTaxonomyTest {

    @Test
    fun `genre whitelist is exactly the requested canonical list`() {
        assertEquals(
            listOf(
                "Pop", "Rock", "Indie", "Alternative", "Hip-Hop", "UK Rap", "Drill", "Trap",
                "R&B", "Soul", "Electronic", "House", "Techno", "Drum & Bass", "Dubstep", "Lo-Fi",
                "Ambient", "Jazz", "Classical", "Metal", "Punk", "Folk", "Acoustic", "Country",
                "Reggae", "Latin", "Afrobeat", "Soundtrack", "Spoken/Podcast", "Unclassified"
            ),
            DeepSeekTaxonomy.GENRE_WHITELIST
        )
    }

    @Test
    fun `version tag whitelist is exactly the requested list`() {
        assertEquals(
            listOf(
                "Slowed", "Reverb", "Slowed + Reverb", "Remix", "Live", "Acoustic",
                "Instrumental", "Karaoke", "Cover", "Sped Up", "Extended", "Radio Edit", "Demo",
                "Lo-Fi", "Edit"
            ),
            DeepSeekTaxonomy.VERSION_TAG_WHITELIST
        )
    }

    @Test
    fun `genre aliases normalize to canonical casing`() {
        assertEquals("Hip-Hop", DeepSeekTaxonomy.canonicalGenre("hip hop"))
        assertEquals("Hip-Hop", DeepSeekTaxonomy.canonicalGenre("RAP"))
        assertEquals("UK Rap", DeepSeekTaxonomy.canonicalGenre("ukrap"))
        assertEquals("R&B", DeepSeekTaxonomy.canonicalGenre("R n B"))
        assertEquals("Drum & Bass", DeepSeekTaxonomy.canonicalGenre("DnB"))
        assertEquals("Lo-Fi", DeepSeekTaxonomy.canonicalGenre("lofi"))
        assertEquals("Afrobeat", DeepSeekTaxonomy.canonicalGenre("Afrobeats"))
        assertEquals("Electronic", DeepSeekTaxonomy.canonicalGenre("EDM"))
        assertEquals("Spoken/Podcast", DeepSeekTaxonomy.canonicalGenre("spoken word"))
        assertEquals("Unclassified", DeepSeekTaxonomy.canonicalGenre("other"))
        assertNull(DeepSeekTaxonomy.canonicalGenre("K-Pop"))
    }

    @Test
    fun `version tags normalize casing aliases and duplicates`() {
        val result = DeepSeekTaxonomy.normalizeVersionTags(
            listOf("slowed + reverb", "Slowed+Reverb", "Slowed and Reverb", "SPED UP", "lofi")
        )
        assertEquals(listOf("Slowed + Reverb", "Sped Up", "Lo-Fi"), result.tags)
        assertFalse(result.hadInvalidTags)
    }

    @Test
    fun `invalid version tags are dropped and reported`() {
        val result = DeepSeekTaxonomy.normalizeVersionTags(listOf("Remix", "Remastered"))
        assertEquals(listOf("Remix"), result.tags)
        assertTrue(result.hadInvalidTags)
    }

    @Test
    fun `genres are limited to the whitelist deduped and capped at three`() {
        val normalized = DeepSeekTaxonomy.normalizeGenres(
            listOf("rock", "ROCK", "Jazz", "EDM", "Metal", "Punk", "Not A Genre"),
            emptyList()
        )
        assertEquals(listOf("Rock", "Jazz", "Electronic"), normalized.genres)
        assertFalse(normalized.isEmpty)
        assertTrue(normalized.hadInvalidGenre)
        assertTrue(normalized.hadOverflow)
    }

    @Test
    fun `empty genres fall back to Unclassified and are marked empty`() {
        val normalized = DeepSeekTaxonomy.normalizeGenres(emptyList(), emptyList())
        assertEquals(listOf("Unclassified"), normalized.genres)
        assertTrue(normalized.isEmpty)
        assertFalse(normalized.hadInvalidGenre)
    }

    @Test
    fun `a version tag is removed from genres instead of being duplicated`() {
        val normalized = DeepSeekTaxonomy.normalizeGenres(
            listOf("Lo-Fi", "Slowed", "Hip-Hop"),
            listOf("Lo-Fi")
        )
        assertEquals(listOf("Hip-Hop"), normalized.genres)
        assertTrue(normalized.hadVersionOverlap)
        assertTrue(normalized.hadInvalidGenre)
    }
}
