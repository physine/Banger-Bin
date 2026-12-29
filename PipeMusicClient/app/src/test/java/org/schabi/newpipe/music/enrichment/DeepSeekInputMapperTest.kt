package org.schabi.newpipe.music.enrichment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackEntity

class DeepSeekInputMapperTest {

    private fun track(
        type: Int = TRACK_TYPE_STREAM,
        title: String = "Raw Title",
        artist: String = "Uploader",
        album: String = "Album",
        serviceId: Int = 0
    ) = TrackEntity(
        identity = "test|$type|$title",
        type = type,
        title = title,
        artist = artist,
        album = album,
        durationMs = 180_000L,
        serviceId = serviceId
    )

    @Test
    fun `batch size stays in the required 25 to 40 range`() {
        assertTrue(DeepSeekInputMapper.BATCH_SIZE in 25..40)
        assertTrue(DeepSeekInputMapper.MAX_BATCH_SIZE in 25..40)
    }

    @Test
    fun `stream input contains text only and the listed source`() {
        val input = DeepSeekInputMapper.create(
            track(title = "Real Artist - Real Song (Official Video)", artist = "Real Artist"),
            listOf("Hip-Hop")
        )
        assertEquals("Real Artist - Real Song", input.rawTitle)
        assertEquals("Real Artist", input.uploader)
        assertEquals("YOUTUBE", input.source)
        assertEquals(180L, input.durationSec)
        assertEquals("Hip-Hop", input.embeddedTags.genre)
        assertNull(input.embeddedTags.artist)
        assertNull(input.embeddedTags.album)
        assertNull(input.embeddedTags.title)
        assertNull(input.embeddedTags.year)
        assertEquals("Real Artist - Real Song", input.toJson().getString("rawTitle"))
    }

    @Test
    fun `local input carries embedded tags and uses LOCAL`() {
        val input = DeepSeekInputMapper.create(
            track(
                type = TRACK_TYPE_LOCAL,
                title = "Local Song (Official Audio)",
                artist = "Local Artist",
                album = "Local Album"
            ).copy(year = 2024, primaryArtistName = null),
            listOf("Rock", "Indie")
        )
        assertEquals("Local Song", input.rawTitle)
        assertEquals("LOCAL", input.source)
        assertEquals("", input.uploader)
        assertEquals("Local Song (Official Audio)", input.embeddedTags.title)
        assertEquals("Local Artist", input.embeddedTags.artist)
        assertEquals("Local Album", input.embeddedTags.album)
        assertEquals("Rock, Indie", input.embeddedTags.genre)
        assertEquals(2024, input.embeddedTags.year)
    }

    @Test
    fun `sources map legacy service ids`() {
        assertEquals("SOUNDCLOUD", DeepSeekInputMapper.sourceOf(track(serviceId = 1)))
        assertEquals("BANDCAMP", DeepSeekInputMapper.sourceOf(track(serviceId = 4)))
        assertEquals("PEERTUBE", DeepSeekInputMapper.sourceOf(track(serviceId = 3)))
        assertEquals("BILIBILI", DeepSeekInputMapper.sourceOf(track(serviceId = 5)))
        assertEquals("OTHER", DeepSeekInputMapper.sourceOf(track(serviceId = 99)))
    }

    @Test
    fun `skip rule requires clean title primary artist canonical genre and no noise`() {
        val base = track().copy(
            rawTitle = "Real Song",
            cleanTitle = "Real Song",
            primaryArtistName = "Real Artist"
        )
        assertTrue(DeepSeekSkipRules.shouldSkip(base, listOf("Hip-Hop")))
        assertTrue(!DeepSeekSkipRules.shouldSkip(base, listOf("Not A Genre")))
        assertTrue(!DeepSeekSkipRules.shouldSkip(base.copy(cleanTitle = null), listOf("Hip-Hop")))
        assertTrue(
            !DeepSeekSkipRules.shouldSkip(
                base.copy(primaryArtistName = null),
                listOf("Hip-Hop")
            )
        )
        assertTrue(
            !DeepSeekSkipRules.shouldSkip(
                base.copy(rawTitle = "Real Song (Official Video)"),
                listOf("Hip-Hop")
            )
        )
    }

    @Test
    fun `cache key is stable and changes with each API-visible field`() {
        val input = DeepSeekTrackInput(
            id = "1",
            rawTitle = "Song",
            uploader = "Uploader",
            durationSec = 180L,
            source = "YOUTUBE",
            descriptionSnippet = "",
            embeddedTags = DeepSeekEmbeddedTags(genre = "Rock", year = 2024)
        )
        val hash = EnrichmentCacheKey.compute(input)
        assertEquals(64, hash.length)
        assertEquals(hash, EnrichmentCacheKey.compute(input.copy(id = "99")))
        assertNotEquals(hash, EnrichmentCacheKey.compute(input.copy(rawTitle = "Other Song")))
        assertNotEquals(hash, EnrichmentCacheKey.compute(input.copy(uploader = "Other")))
        assertNotEquals(hash, EnrichmentCacheKey.compute(input.copy(durationSec = 181L)))
        assertNotEquals(hash, EnrichmentCacheKey.compute(input.copy(source = "SOUNDCLOUD")))
        assertNotEquals(
            hash,
            EnrichmentCacheKey.compute(input.copy(embeddedTags = input.embeddedTags.copy(year = 2025)))
        )
    }

    @Test
    fun `cache key normalizes title and uploader case and spacing`() {
        val input = DeepSeekTrackInput(
            id = "1",
            rawTitle = "  Real   Song ",
            uploader = "Uploader",
            durationSec = 180L,
            source = "YOUTUBE",
            descriptionSnippet = "",
            embeddedTags = DeepSeekEmbeddedTags()
        )
        val other = input.copy(rawTitle = "real song", uploader = "UPLOADER", source = "youtube")
        assertEquals(EnrichmentCacheKey.compute(input), EnrichmentCacheKey.compute(other))
    }
}
