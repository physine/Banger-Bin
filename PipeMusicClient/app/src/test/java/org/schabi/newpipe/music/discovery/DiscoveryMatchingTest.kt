package org.schabi.newpipe.music.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackEntity

class DiscoveryMatchingTest {

    @Test
    fun `live in an ordinary title is not a version tag`() {
        assertTrue(DiscoveryVersionTags.extract("Oasis - Live Forever").isEmpty())
        assertTrue(DiscoveryVersionTags.extract("Live Forever").isEmpty())
        assertTrue(DiscoveryVersionTags.extract("Cover Me").isEmpty())
    }

    @Test
    fun `bracket separator and suffix version tags are canonical`() {
        assertEquals(
            setOf("Slowed + Reverb"),
            DiscoveryVersionTags.extract("Song (Slowed + Reverb)")
        )
        assertEquals(setOf("Remix"), DiscoveryVersionTags.extract("Song - Remix"))
        assertEquals(setOf("Live"), DiscoveryVersionTags.extract("Oasis - Live at Wembley"))
        assertEquals(setOf("Radio Edit"), DiscoveryVersionTags.extract("Song [Radio Edit]"))
        assertEquals(setOf("Sped Up"), DiscoveryVersionTags.extract("Song (Sped Up)"))
        assertEquals(setOf("Remix"), DiscoveryVersionTags.extract("Song Remix"))
        assertEquals(emptySet<String>(), DiscoveryVersionTags.extract("Song (Official Video)"))
    }

    @Test
    fun `slowed and reverb collapse to one compound tag`() {
        assertEquals(
            setOf("Slowed + Reverb"),
            DiscoveryVersionTags.extract("Song (Slowed) (Reverb)")
        )
        assertEquals(
            setOf("Slowed + Reverb"),
            DiscoveryVersionTags.extract("Song - Slowed and Reverb")
        )
        assertTrue(
            DiscoveryVersionTags.same(
                setOf("Slowed + Reverb"),
                setOf("Slowed", "Reverb")
            )
        )
    }

    @Test
    fun `version guard rejects plain versus remix`() {
        assertFalse(
            DiscoveryVersionTags.same(
                setOf("Remix"),
                emptySet()
            )
        )
        assertFalse(
            DiscoveryVersionTags.same(
                setOf("Live"),
                setOf("Acoustic")
            )
        )
    }

    @Test
    fun `track tags use stored enrichment and do not invent live from a song title`() {
        val plain = TrackEntity(
            identity = "track-1",
            type = TRACK_TYPE_STREAM,
            title = "Live Forever",
            artist = "Oasis",
            album = "Definitely Maybe",
            durationMs = 276_000,
            versionTagsJson = "[]"
        )
        assertTrue(DiscoveryVersionTags.fromTrack(plain).isEmpty())

        val enriched = plain.copy(versionTagsJson = """["Live"]""")
        assertEquals(setOf("Live"), DiscoveryVersionTags.fromTrack(enriched))
    }

    @Test
    fun `fuzzy score rewards artist title and matching duration`() {
        val good = DiscoveryMatch.score(
            candidateTitle = "Song",
            candidateArtist = "Artist",
            candidateDurationSec = 200,
            resultTitle = "Artist - Song (Official Video)",
            resultArtist = "ArtistVEVO",
            resultDurationSec = 202
        )
        assertTrue("Expected strong match, got $good", good > 0.85)

        val weak = DiscoveryMatch.score(
            candidateTitle = "Song",
            candidateArtist = "Artist",
            candidateDurationSec = 200,
            resultTitle = "Completely Different",
            resultArtist = "Someone Else",
            resultDurationSec = 500
        )
        assertTrue("Expected weak match, got $weak", weak < 0.5)
    }

    @Test
    fun `duration has a five second match window`() {
        assertEquals(1.0, DiscoveryMatch.durationScore(100, 105), 0.0001)
        assertEquals(0.5, DiscoveryMatch.durationScore(100, 115), 0.0001)
        assertEquals(0.5, DiscoveryMatch.durationScore(null, 120), 0.0001)
        assertEquals(0.0, DiscoveryMatch.durationScore(100, 200), 0.0001)
    }

    @Test
    fun `exact title from another artist is not compatible`() {
        assertTrue(DiscoveryMatch.artistCompatible("Artist", "ArtistVEVO", "Song"))
        assertTrue(DiscoveryMatch.artistCompatible("Artist", "Label", "Artist - Song"))
        assertFalse(DiscoveryMatch.artistCompatible("Artist", "Other", "Song"))
        assertFalse(DiscoveryMatch.artistCompatible("Artist", "Other", "Different"))
    }

    @Test
    fun `duration compatibility requires the five second window`() {
        assertTrue(DiscoveryMatch.durationCompatible(100, 105))
        assertFalse(DiscoveryMatch.durationCompatible(100, 106))
        assertTrue(DiscoveryMatch.durationCompatible(null, 106))
        assertTrue(DiscoveryMatch.durationCompatible(100, null))
    }
}
