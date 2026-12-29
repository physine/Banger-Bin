package org.schabi.newpipe.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.music.linked.LinkedPlaylistEntry
import org.schabi.newpipe.music.linked.LinkedPlaylistMerge
import org.schabi.newpipe.music.linked.PlaylistLinks

class LinkedPlaylistTest {

    @Test
    fun youtubeShareLinksMapToOneCanonicalPlaylistAndUrl() {
        val variants = listOf(
            "https://www.youtube.com/playlist?list=PL123abc",
            "https://youtube.com/playlist?list=PL123abc&si=tracking",
            "https://music.youtube.com/watch?v=abc&list=PL123abc",
            "youtube.com/playlist?list=PL123abc"
        )

        variants.forEach { url ->
            assertEquals("PL123abc", PlaylistLinks.youtubeListId(url))
            assertEquals(
                "youtube:playlist:PL123abc",
                PlaylistLinks.canonicalKey(PlaylistLinks.YOUTUBE_SERVICE_ID, url)
            )
        }
        assertEquals(
            "https://www.youtube.com/playlist?list=PL123abc",
            PlaylistLinks.canonicalUrl(
                PlaylistLinks.YOUTUBE_SERVICE_ID,
                variants[1]
            )
        )
    }

    @Test
    fun otherServicesUseServiceAndUrlAsFallbackIdentity() {
        val url = "https://soundcloud.com/artist/sets/mix"
        assertEquals("service:1:$url", PlaylistLinks.canonicalKey(1, url))
        assertEquals(url, PlaylistLinks.canonicalUrl(1, url))
    }

    @Test
    fun linkDetectionAcceptsSchemesAndKnownHostsAndNormalizesToHttps() {
        assertTrue(PlaylistLinks.isLink("https://youtube.com/playlist?list=PL1"))
        assertTrue(PlaylistLinks.isLink("youtube.com/playlist?list=PL1"))
        assertTrue(PlaylistLinks.isLink("www.youtube.com/playlist?list=PL1"))
        assertTrue(PlaylistLinks.isLink("youtu.be/abc"))
        assertFalse(PlaylistLinks.isLink("just a search"))
        assertFalse(PlaylistLinks.isLink(""))
        assertEquals(
            "https://youtube.com/playlist?list=PL1",
            PlaylistLinks.normalizeLink("youtube.com/playlist?list=PL1")
        )
        assertEquals(
            "http://example.com",
            PlaylistLinks.normalizeLink("http://example.com")
        )
    }

    @Test
    fun syncMirrorsRemoteOrderAddsNewTracksAndRemovesUnseenRemoteTracks() {
        val existing = listOf(
            LinkedPlaylistEntry(10, remoteManaged = true),
            LinkedPlaylistEntry(20, remoteManaged = false),
            LinkedPlaylistEntry(30, remoteManaged = true),
            LinkedPlaylistEntry(40, remoteManaged = false)
        )

        val merged = LinkedPlaylistMerge.merge(
            remoteTrackIds = listOf(30, 50, 10, 30),
            existing = existing
        )

        assertEquals(
            listOf(
                LinkedPlaylistEntry(30, remoteManaged = true),
                LinkedPlaylistEntry(50, remoteManaged = true),
                LinkedPlaylistEntry(10, remoteManaged = true),
                LinkedPlaylistEntry(20, remoteManaged = false),
                LinkedPlaylistEntry(40, remoteManaged = false)
            ),
            merged
        )
    }

    @Test
    fun manualTrackThatBecomesRemoteIsPromotedWithoutDuplication() {
        val merged = LinkedPlaylistMerge.merge(
            remoteTrackIds = listOf(1, 2),
            existing = listOf(
                LinkedPlaylistEntry(2, remoteManaged = false),
                LinkedPlaylistEntry(3, remoteManaged = true),
                LinkedPlaylistEntry(4, remoteManaged = false)
            )
        )

        assertEquals(
            listOf(
                LinkedPlaylistEntry(1, true),
                LinkedPlaylistEntry(2, true),
                LinkedPlaylistEntry(4, false)
            ),
            merged
        )
    }

    @Test
    fun syncNameFollowsRemoteNameUntilUserRenamesIt() {
        assertEquals(
            "Road Trip",
            LinkedPlaylistMerge.resolveName("Old name", "Old name", "Road Trip")
        )
        assertEquals(
            "Road Trip",
            LinkedPlaylistMerge.resolveName("Old name", null, "Road Trip")
        )
        assertEquals(
            "My custom name",
            LinkedPlaylistMerge.resolveName("My custom name", "Old name", "Road Trip")
        )
        assertEquals(
            "My custom name",
            LinkedPlaylistMerge.resolveName("My custom name", "Old name", " ")
        )
    }
}
