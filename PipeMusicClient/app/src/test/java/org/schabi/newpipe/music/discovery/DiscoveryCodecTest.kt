package org.schabi.newpipe.music.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiscoveryCodecTest {

    private fun entry(id: String, ownership: DiscoveryOwnership = DiscoveryOwnership.UNIQUE) =
        DiscoveryEntry(
            id = id,
            title = "Title $id",
            artist = "Artist $id",
            artworkUrl = "https://example.test/art.jpg",
            durationHintSec = 123,
            source = DiscoverySource.YOUTUBE,
            reasonLabel = "Because you played something",
            confidence = 0.75f,
            type = DiscoveryEntryType.FRESH,
            resolvedSong = DiscoverySong(
                serviceId = 0,
                url = "https://example.test/watch?v=$id",
                title = "Title $id",
                artist = "Uploader $id",
                durationMs = 123_000,
                thumbnailUrl = "https://example.test/thumb.jpg"
            ),
            existingTrackId = if (ownership == DiscoveryOwnership.OWNED) 7L else null,
            variantOfTrackId = if (ownership == DiscoveryOwnership.VARIANT) 8L else null,
            ownership = ownership,
            queryOrUrl = "Artist $id Title $id"
        )

    @Test
    fun `feed round trips through the private JSON codec`() {
        val local = DiscoveryEntry(
            id = "local:1",
            title = "Local Song",
            artist = "Local Artist",
            artworkUrl = null,
            durationHintSec = 90,
            source = DiscoverySource.LOCAL,
            reasonLabel = "Because you played Local Artist",
            confidence = 1f,
            type = DiscoveryEntryType.BECAUSE_YOU_PLAYED,
            localTrackId = 1L,
            existingTrackId = 1L,
            ownership = DiscoveryOwnership.OWNED,
            queryOrUrl = ""
        )
        val feed = DiscoveryFeed(
            generatedAt = 1_700_000_000_000L,
            dailyMixes = listOf(
                DiscoveryMix(
                    id = "mix:daily-mix-rock",
                    title = "Daily Mix · Rock",
                    subtitle = "2 songs",
                    artworkUrl = null,
                    entries = listOf(local)
                )
            ),
            becauseTitle = "Because you played Local Artist",
            because = listOf(local),
            fresh = listOf(
                entry("unique"),
                entry("owned", DiscoveryOwnership.OWNED),
                entry("variant", DiscoveryOwnership.VARIANT)
            ),
            fromCache = true
        )

        val decoded = DiscoveryCodec.decode(DiscoveryCodec.encode(feed))

        assertEquals(feed, decoded)
    }

    @Test
    fun `invalid cache JSON is ignored`() {
        assertNull(DiscoveryCodec.decode("not json"))
    }
}
