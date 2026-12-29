package org.schabi.newpipe.music.enrichment

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekResultValidatorTest {

    @Test
    fun `valid output is canonicalized and fields are cleaned`() {
        val raw = JSONObject()
            .put("id", "7")
            .put("title", "  Real   Song  ")
            .put("primaryArtist", "Real Artist")
            .put("featuredArtists", JSONArray().put("Feature").put("feature").put("Real Artist"))
            .put("album", "Album")
            .put("year", 2024)
            .put("genres", JSONArray().put("hip hop").put("Rock").put("HIP HOP"))
            .put("versionTags", JSONArray().put("slowed+reverb").put("Slowed + Reverb"))
            .put("uploaderOrLabel", "Label")
            .put("confidence", 0.95)
        val result = DeepSeekResultValidator.validate(raw, "7")
        assertEquals("7", result.id)
        assertEquals("Real Song", result.title)
        assertEquals("Real Artist", result.primaryArtist)
        assertEquals(listOf("Feature"), result.featuredArtists)
        assertEquals("Album", result.album)
        assertEquals(2024, result.year)
        assertEquals(listOf("Hip-Hop", "Rock"), result.genres)
        assertEquals(listOf("Slowed + Reverb"), result.versionTags)
        assertEquals("Label", result.uploaderOrLabel)
        assertEquals(0.95f, result.confidence, 0.0001f)
        assertFalse(result.needsReview)
    }

    @Test
    fun `low confidence and empty genres require review and default to Unclassified`() {
        val raw = JSONObject()
            .put("id", "1")
            .put("title", "Song")
            .put("primaryArtist", "Artist")
            .put("featuredArtists", JSONArray())
            .put("album", JSONObject.NULL)
            .put("year", JSONObject.NULL)
            .put("genres", JSONArray())
            .put("versionTags", JSONArray())
            .put("uploaderOrLabel", JSONObject.NULL)
            .put("confidence", 0.4)
        val result = DeepSeekResultValidator.validate(raw)
        assertEquals(listOf("Unclassified"), result.genres)
        assertNull(result.album)
        assertNull(result.year)
        assertNull(result.uploaderOrLabel)
        assertTrue(result.needsReview)

        val confidentButEmpty = JSONObject(raw.toString()).put("confidence", 0.9)
        val emptyGenres = DeepSeekResultValidator.validate(confidentButEmpty)
        assertEquals(listOf("Unclassified"), emptyGenres.genres)
        assertTrue(emptyGenres.needsReview)
    }

    @Test
    fun `non-whitelist genres are dropped and require review`() {
        val raw = JSONObject()
            .put("id", "2")
            .put("title", "Song")
            .put("primaryArtist", "Artist")
            .put("featuredArtists", JSONArray())
            .put("album", JSONObject.NULL)
            .put("year", JSONObject.NULL)
            .put("genres", JSONArray().put("K-Pop").put("Pop"))
            .put("versionTags", JSONArray())
            .put("uploaderOrLabel", JSONObject.NULL)
            .put("confidence", 0.9)
        val result = DeepSeekResultValidator.validate(raw)
        assertEquals(listOf("Pop"), result.genres)
        assertTrue(result.needsReview)
    }

    @Test
    fun `version tags never appear in genres and invalid tags are removed`() {
        val raw = JSONObject()
            .put("id", "3")
            .put("title", "Song")
            .put("primaryArtist", "Artist")
            .put("featuredArtists", JSONArray())
            .put("album", "Album")
            .put("year", 2020)
            .put("genres", JSONArray().put("Lo-Fi").put("Pop"))
            .put("versionTags", JSONArray().put("Lo-Fi").put("Remastered"))
            .put("uploaderOrLabel", "Label")
            .put("confidence", 0.8)
        val result = DeepSeekResultValidator.validate(raw)
        assertEquals(listOf("Pop"), result.genres)
        assertEquals(listOf("Lo-Fi"), result.versionTags)
        assertTrue(result.needsReview)
    }

    @Test
    fun `more than three genres are truncated and flagged`() {
        val raw = JSONObject()
            .put("id", "4")
            .put("title", "Song")
            .put("primaryArtist", "Artist")
            .put("featuredArtists", JSONArray())
            .put("album", JSONObject.NULL)
            .put("year", JSONObject.NULL)
            .put("genres", JSONArray().put("Pop").put("Rock").put("Jazz").put("Soul"))
            .put("versionTags", JSONArray())
            .put("uploaderOrLabel", JSONObject.NULL)
            .put("confidence", 0.9)
        val result = DeepSeekResultValidator.validate(raw)
        assertEquals(listOf("Pop", "Rock", "Jazz"), result.genres)
        assertTrue(result.needsReview)
    }

    @Test
    fun `missing required text and invalid year require review`() {
        val raw = JSONObject()
            .put("id", "5")
            .put("title", " ")
            .put("primaryArtist", JSONObject.NULL)
            .put("featuredArtists", JSONArray())
            .put("album", JSONObject.NULL)
            .put("year", 0)
            .put("genres", JSONArray().put("Pop"))
            .put("versionTags", JSONArray())
            .put("uploaderOrLabel", JSONObject.NULL)
            .put("confidence", 0.9)
        val result = DeepSeekResultValidator.validate(raw)
        assertEquals("", result.primaryArtist)
        assertNull(result.year)
        assertTrue(result.needsReview)
    }

    @Test
    fun `fallback id and bounded confidence work`() {
        val raw = JSONObject()
            .put("title", "Song")
            .put("primaryArtist", "Artist")
            .put("featuredArtists", JSONArray())
            .put("album", JSONObject.NULL)
            .put("year", JSONObject.NULL)
            .put("genres", JSONArray().put("Pop"))
            .put("versionTags", JSONArray())
            .put("uploaderOrLabel", JSONObject.NULL)
            .put("confidence", 2.0)
        val result = DeepSeekResultValidator.validate(raw, expectedId = "9")
        assertEquals("9", result.id)
        assertEquals(1f, result.confidence, 0.0001f)
        assertTrue(result.needsReview)
    }
}
