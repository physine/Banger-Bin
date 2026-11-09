package org.schabi.newpipe.music.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergerTest {

    private val base = library(
        playlist("p1", "Mix", "a", "b", "c"),
        playlist("p2", "Chill", "x"),
        favorites = listOf("a", "x")
    )

    @Test
    fun `no remote file uploads the local library as is`() {
        val local = library(playlist("p1", "Mix", "a"))
        assertEquals(local.normalized(), SyncMerger.merge(base, local, null))
    }

    @Test
    fun `without a base both sides are united and nothing is deleted`() {
        val local = library(playlist("l", "Local", "a"), favorites = listOf("a"))
        val remote = library(playlist("r", "Remote", "b"), favorites = listOf("b"))
        val merged = SyncMerger.merge(null, local, remote)
        assertEquals(listOf("a"), merged.ids("l"))
        assertEquals(listOf("b"), merged.ids("r"))
        assertEquals(setOf("a", "b"), merged.favoriteIds())
    }

    @Test
    fun `unchanged local takes remote changes exactly`() {
        val remote = library(
            playlist("p1", "Mix 2", "c", "a", "d"),
            playlist("p3", "New", "n"),
            favorites = listOf("x", "n")
        )
        val merged = SyncMerger.merge(base, base, remote)
        assertTrue(merged.sameContent(remote))
        assertEquals(listOf("c", "a", "d"), merged.ids("p1"))
    }

    @Test
    fun `unchanged remote takes local changes exactly`() {
        val local = base.removeFrom("p1", "b").addTo("p1", "e").rename("p2", "Calm")
        val merged = SyncMerger.merge(base, local, base)
        assertTrue(merged.sameContent(local))
    }

    @Test
    fun `additions on both sides are kept and removals on either side are applied`() {
        val local = base.addTo("p1", "l1").removeFrom("p1", "b")
        val remote = base.addTo("p1", "r1").removeFrom("p1", "c")
        val merged = SyncMerger.merge(base, local, remote)
        assertEquals(listOf("a", "l1", "r1"), merged.ids("p1"))
    }

    @Test
    fun `a song removed on one side is not brought back by the other`() {
        val local = base.removeFrom("p1", "b")
        val merged = SyncMerger.merge(base, local, base.addTo("p2", "y"))
        assertEquals(listOf("a", "c"), merged.ids("p1"))
        assertEquals(listOf("x", "y"), merged.ids("p2"))
    }

    @Test
    fun `remote additions inserted in the middle stay before the song that follows them`() {
        val local = base.removeFrom("p1", "c") // local changed, so local order leads
        val remote = base.copy(
            playlists = base.playlists.map {
                if (it.uid == "p1") it.copy(tracks = listOf(track("a"), track("r"), track("b"), track("c"))) else it
            }
        )
        val merged = SyncMerger.merge(base, local, remote)
        assertEquals(listOf("a", "r", "b"), merged.ids("p1"))
    }

    @Test
    fun `remote additions at the start go first`() {
        val local = base.addTo("p1", "l")
        val remote = base.copy(
            playlists = base.playlists.map {
                if (it.uid == "p1") it.copy(tracks = listOf(track("r")) + it.tracks) else it
            }
        )
        assertEquals(listOf("r", "a", "b", "c", "l"), SyncMerger.merge(base, local, remote).ids("p1"))
    }

    @Test
    fun `local reorder wins over remote additions which are still kept`() {
        val local = base.copy(
            playlists = base.playlists.map {
                if (it.uid == "p1") it.copy(tracks = listOf(track("c"), track("b"), track("a"))) else it
            }
        )
        val remote = base.addTo("p1", "d")
        assertEquals(listOf("c", "b", "a", "d"), SyncMerger.merge(base, local, remote).ids("p1"))
    }

    @Test
    fun `remote reorder is taken when local only changed something else`() {
        val local = base.rename("p2", "Calm")
        val remote = base.copy(
            playlists = base.playlists.map {
                if (it.uid == "p1") it.copy(tracks = listOf(track("b"), track("c"), track("a"))) else it
            }
        )
        val merged = SyncMerger.merge(base, local, remote)
        assertEquals(listOf("b", "c", "a"), merged.ids("p1"))
        assertEquals("Calm", merged.playlists.first { it.uid == "p2" }.name)
    }

    @Test
    fun `rename on one side wins, local rename wins when both renamed`() {
        assertEquals("R", SyncMerger.merge(base, base, base.rename("p1", "R")).playlists.first { it.uid == "p1" }.name)
        assertEquals("L", SyncMerger.merge(base, base.rename("p1", "L"), base).playlists.first { it.uid == "p1" }.name)
        assertEquals(
            "L",
            SyncMerger.merge(base, base.rename("p1", "L"), base.rename("p1", "R")).playlists.first { it.uid == "p1" }.name
        )
    }

    @Test
    fun `playlist deleted on one side and untouched on the other is deleted`() {
        assertNull(SyncMerger.merge(base, base.without("p2"), base).ids("p2"))
        assertNull(SyncMerger.merge(base, base, base.without("p2")).ids("p2"))
    }

    @Test
    fun `playlist deleted on one side but changed on the other is kept`() {
        val keptRemotely = SyncMerger.merge(base, base.without("p2"), base.addTo("p2", "y"))
        assertEquals(listOf("x", "y"), keptRemotely.ids("p2"))
        val keptLocally = SyncMerger.merge(base, base.rename("p2", "Calm"), base.without("p2"))
        assertEquals("Calm", keptLocally.playlists.first { it.uid == "p2" }.name)
    }

    @Test
    fun `playlist deleted on both sides stays deleted`() {
        assertNull(SyncMerger.merge(base, base.without("p2"), base.without("p2")).ids("p2"))
    }

    @Test
    fun `new playlists from both sides are kept`() {
        val merged = SyncMerger.merge(
            base,
            base.with(playlist("l", "Local", "1")),
            base.with(playlist("r", "Remote", "2"))
        )
        assertEquals(listOf("1"), merged.ids("l"))
        assertEquals(listOf("2"), merged.ids("r"))
    }

    @Test
    fun `favourites merge like a set with additions and removals`() {
        val local = base.copy(favorites = listOf(track("a"), track("l")))   // removed x, added l
        val remote = base.copy(favorites = listOf(track("x"), track("a"), track("r")))   // added r
        assertEquals(setOf("a", "l", "r"), SyncMerger.merge(base, local, remote).favoriteIds())
    }

    @Test
    fun `remote metadata is preferred and empty titles fall back to local`() {
        val local = library(SyncPlaylist("p", "P", 1, listOf(track("a").copy(title = "local title"))))
        val remote = library(SyncPlaylist("p", "P", 1, listOf(track("a").copy(title = ""))))
        assertEquals("local title", SyncMerger.merge(null, local, remote).playlists[0].tracks[0].title)
        val remote2 = library(SyncPlaylist("p", "P", 1, listOf(track("a").copy(title = "remote title"))))
        assertEquals("remote title", SyncMerger.merge(null, local, remote2).playlists[0].tracks[0].title)
    }

    @Test
    fun `merge keeps the earliest creation time`() {
        val local = library(playlist("p", "P", "a", createdAt = 50))
        val remote = library(playlist("p", "P", "a", createdAt = 30))
        assertEquals(30, SyncMerger.merge(null, local, remote).playlists[0].createdAt)
        val unknown = library(playlist("p", "P", "a", createdAt = 0))
        assertEquals(50, SyncMerger.merge(null, local, unknown).playlists[0].createdAt)
    }

    @Test
    fun `playlists with the same name are paired when neither side knows the other`() {
        val local = library(playlist("local-1", "Mix", "a"), playlist("local-2", "Solo", "s"))
        val remote = library(playlist("remote-1", " mix ", "b"))
        val remap = SyncMerger.adoptRemoteIds(null, local, remote)
        assertEquals(mapOf("local-1" to "remote-1"), remap)
        val merged = SyncMerger.merge(null, local.withUids(remap), remote)
        assertEquals(listOf("a", "b"), merged.ids("remote-1"))
        assertEquals(listOf("s"), merged.ids("local-2"))
        assertEquals(2, merged.playlists.size)
    }

    @Test
    fun `known playlists are never paired by name`() {
        val local = library(playlist("p1", "Mix", "a"))
        val remote = library(playlist("p1", "Mix", "a"), playlist("other", "Mix", "b"))
        assertTrue(SyncMerger.adoptRemoteIds(null, local, remote).isEmpty())
        // a remote playlist that this device already deleted (it is in the base) stays deleted
        val base = library(playlist("gone", "Old", "z"))
        val remote2 = library(playlist("gone", "Old", "z"))
        val local2 = library(playlist("new", "Old", "y"))
        assertTrue(SyncMerger.adoptRemoteIds(base, local2, remote2).isEmpty())
    }

    @Test
    fun `duplicate names pair one to one in creation order`() {
        val local = library(playlist("l1", "A", createdAt = 1), playlist("l2", "A", createdAt = 2), playlist("l3", "A", createdAt = 3))
        val remote = library(playlist("r1", "A", createdAt = 5), playlist("r2", "A", createdAt = 6))
        assertEquals(mapOf("l1" to "r1", "l2" to "r2"), SyncMerger.adoptRemoteIds(null, local, remote))
    }

    @Test
    fun `mergeTracks handles empty and duplicate lists`() {
        assertTrue(SyncMerger.mergeTracks(emptyList(), emptyList(), emptyList()).isEmpty())
        val merged = SyncMerger.mergeTracks(emptyList(), listOf(track("a"), track("a")), listOf(track("a")))
        assertEquals(listOf("0|https://example.com/watch?v=a"), merged.map { it.key })
    }

    @Test
    fun `merging is idempotent`() {
        val local = base.addTo("p1", "l").without("p2")
        val remote = base.addTo("p1", "r").with(playlist("n", "New", "n"))
        val once = SyncMerger.merge(base, local, remote)
        val twice = SyncMerger.merge(once, once, once)
        assertEquals(once, twice)
        // the device that produced `remote` converges on the same result when it syncs next
        assertTrue(SyncMerger.merge(base, remote, once).sameContent(once))
    }
}
