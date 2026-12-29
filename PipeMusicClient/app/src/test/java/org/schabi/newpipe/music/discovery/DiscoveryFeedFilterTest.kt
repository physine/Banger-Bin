package org.schabi.newpipe.music.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryFeedFilterTest {

    private fun entry(
        id: String,
        artist: String,
        type: DiscoveryEntryType = DiscoveryEntryType.FRESH
    ) = DiscoveryEntry(
        id = id,
        title = "Song $id",
        artist = artist,
        artworkUrl = null,
        durationHintSec = 100,
        source = DiscoverySource.LOCAL,
        reasonLabel = "Reason",
        confidence = 1f,
        type = type,
        localTrackId = id.removePrefix("local:").toLongOrNull(),
        existingTrackId = id.removePrefix("local:").toLongOrNull(),
        ownership = DiscoveryOwnership.OWNED
    )

    @Test
    fun `hidden artists and skipped entries are removed everywhere`() {
        val feed = DiscoveryFeed(
            dailyMixes = listOf(
                DiscoveryMix(
                    id = "mix:1",
                    title = "Daily Mix · Rock",
                    subtitle = "2 songs",
                    entries = listOf(
                        entry("local:1", "Rock Band"),
                        entry("local:2", "Kept"),
                        entry("local:4", "Skipped")
                    )
                ),
                DiscoveryMix(
                    id = "mix:2",
                    title = "Daily Mix · Pop",
                    subtitle = "1 song",
                    entries = listOf(entry("local:3", "Pop Band"))
                )
            ),
            becauseTitle = "Because you played Rock Band",
            because = listOf(
                entry("local:1", "Rock Band"),
                entry("local:2", "Kept"),
                entry("local:4", "Skipped")
            ),
            fresh = listOf(entry("remote:1", "Rock Band"))
        )

        val filtered = feed.filterHidden(
            hiddenArtists = setOf("rock band"),
            skippedIds = setOf("local:4")
        )

        assertEquals(
            listOf("Daily Mix · Rock", "Daily Mix · Pop"),
            filtered.dailyMixes.map { it.title }
        )
        assertEquals(
            listOf("local:2"),
            filtered.dailyMixes.first().entries.map { it.id }
        )
        assertEquals("Kept", filtered.because.single().artist)
        assertTrue(filtered.fresh.isEmpty())
    }

    @Test
    fun `because title disappears when its row is empty`() {
        val feed = DiscoveryFeed(
            becauseTitle = "Because you played Rock Band",
            because = listOf(entry("local:1", "Rock Band"))
        )

        val filtered = feed.filterHidden(hiddenArtists = setOf("Rock Band"))

        assertNull(filtered.becauseTitle)
        assertTrue(filtered.because.isEmpty())
        assertTrue(filtered.isEmpty)
    }
}
