package org.schabi.newpipe.music.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SyncStateStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val warnings = ArrayList<String>()

    private fun store(dir: File = File(folder.root, "sync")) = SyncStateStore(dir) { warnings.add(it) }

    @Test
    fun `base and version survive a new store instance`() {
        val lib = library(playlist("p", "Mix", "a", "b"), favorites = listOf("a"))
        store().saveBase(lib, "sha-1")

        val reopened = store()
        val loaded = reopened.loadBase()!!

        assertEquals(lib.normalized(), loaded)
        assertEquals("sha-1", reopened.remoteVersion)
        assertTrue(File(folder.root, "sync").listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `no base before the first sync`() {
        assertNull(store().loadBase())
        assertTrue(store().loadLinks().isEmpty())
    }

    @Test
    fun `a corrupt base reads as none instead of failing`() {
        val dir = File(folder.root, "sync").apply { mkdirs() }
        File(dir, "base.json").writeText("{ broken")
        File(dir, "links.json").writeText("[]")
        assertNull(store().loadBase())
        assertTrue(store().loadLinks().isEmpty())
        assertEquals(2, warnings.size)
    }

    @Test
    fun `links round trip and clear removes everything`() {
        val s = store()
        s.saveLinks(mapOf(1L to "u1", 42L to "u42"))
        s.saveBase(library(), null)
        assertEquals(mapOf(1L to "u1", 42L to "u42"), store().loadLinks())

        s.clear()

        assertNull(store().loadBase())
        assertTrue(store().loadLinks().isEmpty())
        assertNull(s.remoteVersion)
    }

    @Test
    fun `local-only songs keep their place when the synced songs change`() {
        // 1,2 synced; 9 local file at index 1; 3 synced
        val existing = listOf(1L to true, 9L to false, 2L to true, 3L to true)
        assertEquals(listOf(3L, 9L, 1L, 4L), PlaylistLayout.rebuild(existing, listOf(3L, 1L, 4L)))
        // local song at the end stays at the end even when the list shrinks
        assertEquals(listOf(5L, 8L), PlaylistLayout.rebuild(listOf(1L to true, 2L to true, 8L to false), listOf(5L)))
        // all synced songs removed
        assertEquals(listOf(8L), PlaylistLayout.rebuild(listOf(1L to true, 8L to false), emptyList()))
        // empty playlist receives songs
        assertEquals(listOf(1L, 2L), PlaylistLayout.rebuild(emptyList(), listOf(1L, 2L, 2L)))
    }
}
