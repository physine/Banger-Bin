package org.schabi.newpipe.music.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LibrarySyncEngineTest {

    @Test
    fun `first sync uploads the local library and sets the base`() = runBlocking {
        val remote = FakeRemote()
        val phone = Device(remote, library(playlist("p", "Mix", "a", "b"), favorites = listOf("a")))

        val report = phone.sync()

        assertTrue(report.uploaded)
        assertFalse(report.changedLocal)
        assertEquals(1, remote.writes)
        assertEquals(listOf("a", "b"), remote.library()!!.ids("p"))
        assertEquals(setOf("a"), remote.library()!!.favoriteIds())
        assertTrue(phone.base.base!!.sameContent(phone.library))
        assertEquals("v1", phone.base.version)
        assertEquals(1, report.playlistCount)
        assertEquals(2, report.trackCount)
        assertEquals(1, report.favoriteCount)
    }

    @Test
    fun `nothing changed means no upload and no local change`() = runBlocking {
        val remote = FakeRemote()
        val phone = Device(remote, library(playlist("p", "Mix", "a")))
        phone.sync()
        val report = phone.sync()
        assertFalse(report.uploaded)
        assertFalse(report.changedLocal)
        assertEquals(1, remote.writes)
        assertEquals(0, phone.local.applies)
    }

    @Test
    fun `a new device downloads the library without uploading`() = runBlocking {
        val remote = FakeRemote()
        Device(remote, library(playlist("p", "Mix", "a", "b"), favorites = listOf("b"))).sync()
        val tablet = Device(remote)

        val report = tablet.sync()

        assertFalse(report.uploaded)
        assertTrue(report.changedLocal)
        assertEquals(listOf("a", "b"), tablet.library.ids("p"))
        assertEquals(setOf("b"), tablet.library.favoriteIds())
        assertEquals(1, remote.writes)
    }

    @Test
    fun `two devices converge after independent edits`() = runBlocking {
        val remote = FakeRemote()
        val phone = Device(remote, library(playlist("p", "Mix", "a", "b", "c")))
        phone.sync()
        val tablet = Device(remote)
        tablet.sync()

        phone.edit { it.addTo("p", "phone").removeFrom("p", "a").with(playlist("ph", "Phone only", "1", createdAt = 2)) }
        tablet.edit { it.addTo("p", "tablet").removeFrom("p", "c").rename("p", "Mix (tablet)") }

        phone.sync()
        tablet.sync()
        phone.sync()

        assertEquals(listOf("b", "tablet", "phone"), phone.library.ids("p"))
        assertTrue(phone.library.sameContent(tablet.library))
        assertTrue(phone.library.sameContent(remote.library()))
        assertEquals("Mix (tablet)", phone.library.playlists.first { it.uid == "p" }.name)
        assertEquals(listOf("1"), tablet.library.ids("ph"))
    }

    @Test
    fun `deleting a playlist on one device deletes it everywhere`() = runBlocking {
        val remote = FakeRemote()
        val phone = Device(remote, library(playlist("p", "Mix", "a"), playlist("q", "Other", "b")))
        phone.sync()
        val tablet = Device(remote)
        tablet.sync()

        phone.edit { it.without("q") }
        phone.sync()
        tablet.sync()

        assertNull(tablet.library.ids("q"))
        assertNull(remote.library()!!.ids("q"))
        assertEquals(listOf("a"), tablet.library.ids("p"))
    }

    @Test
    fun `removed favourite stays removed on the other device`() = runBlocking {
        val remote = FakeRemote()
        val phone = Device(remote, library(favorites = listOf("a", "b")))
        phone.sync()
        val tablet = Device(remote)
        tablet.sync()

        tablet.edit { it.copy(favorites = listOf(track("b"), track("c"))) }
        tablet.sync()
        phone.sync()

        assertEquals(setOf("b", "c"), phone.library.favoriteIds())
    }

    @Test
    fun `concurrent upload from another device is merged instead of overwritten`() = runBlocking {
        val remote = FakeRemote()
        val phone = Device(remote, library(playlist("p", "Mix", "a")))
        phone.sync()
        val tablet = Device(remote)
        tablet.sync()

        phone.edit { it.addTo("p", "phone") }
        tablet.edit { it.addTo("p", "tablet") }
        // The tablet uploads in the moment between the phone reading and writing the file.
        remote.beforeNextWrite = { runBlocking { tablet.sync() } }

        val report = phone.sync()

        assertTrue(report.uploaded)
        // first write conflicted, the retry merged the tablet's song in
        assertEquals(2, remote.writes - 1)
        assertEquals(listOf("a", "phone", "tablet"), remote.library()!!.ids("p"))
        assertEquals(listOf("a", "phone", "tablet"), phone.library.ids("p"))
        tablet.sync()
        assertTrue(tablet.library.sameContent(phone.library))
    }

    @Test
    fun `persistent conflicts give up after the configured attempts`() = runBlocking {
        val remote = object : SyncRemoteStore {
            var reads = 0
            override suspend fun read(): RemoteFile? {
                reads++
                return null
            }

            override suspend fun write(content: ByteArray, expectedVersion: String?): String =
                throw SyncConflictException()
        }
        val local = FakeLocal(library(playlist("p", "Mix", "a")))
        val base = FakeBase()
        val engine = LibrarySyncEngine(local, remote, base, "test", maxAttempts = 3)
        try {
            engine.sync()
            fail("expected a conflict")
        } catch (expected: SyncConflictException) {
        }
        assertEquals(3, remote.reads)
        assertEquals(0, local.applies)
        assertNull(base.base)
    }

    @Test
    fun `a newer remote format is never overwritten`() = runBlocking {
        val remote = FakeRemote()
        remote.content = """{"format":"pipemusic.library","version":9,"playlists":[]}""".toByteArray()
        val phone = Device(remote, library(playlist("p", "Mix", "a")))
        try {
            phone.sync()
            fail("expected unsupported format")
        } catch (expected: UnsupportedSyncFormatException) {
            assertEquals(9, expected.version)
        }
        assertEquals(0, remote.writes)
        assertEquals(0, phone.local.applies)
        assertNull(phone.base.base)
    }

    @Test
    fun `a damaged remote file is never overwritten`() = runBlocking {
        val remote = FakeRemote()
        remote.content = "<html>not json</html>".toByteArray()
        val phone = Device(remote, library(playlist("p", "Mix", "a")))
        try {
            phone.sync()
            fail("expected invalid data")
        } catch (expected: InvalidSyncDataException) {
        }
        assertEquals(0, remote.writes)
    }

    @Test
    fun `an upload failure leaves the device and the base untouched`() = runBlocking {
        val remote = FakeRemote()
        Device(remote, library(playlist("r", "Remote", "x"))).sync()
        val failing = object : SyncRemoteStore {
            override suspend fun read() = remote.read()
            override suspend fun write(content: ByteArray, expectedVersion: String?): String =
                throw java.io.IOException("offline")
        }
        val local = FakeLocal(library(playlist("l", "Local", "y")))
        val base = FakeBase()
        try {
            LibrarySyncEngine(local, failing, base, "test").sync()
            fail("expected IOException")
        } catch (expected: java.io.IOException) {
        }
        assertEquals(0, local.applies)
        assertNull(base.base)
        assertNull(local.library.ids("r"))
    }

    @Test
    fun `reinstalled device pairs its playlists by name instead of duplicating them`() = runBlocking {
        val remote = FakeRemote()
        Device(remote, library(playlist("old-uid", "Road trip", "a", "b"))).sync()
        // Same user, fresh install: the playlist was recreated by hand with a new local uid.
        val reinstalled = Device(remote, library(playlist("new-uid", "Road trip", "b", "c")))

        reinstalled.sync()

        assertEquals(1, reinstalled.library.playlists.size)
        assertEquals("old-uid", reinstalled.library.playlists[0].uid)
        assertEquals(setOf("a", "b", "c"), reinstalled.library.ids("old-uid")!!.toSet())
        assertEquals(1, remote.library()!!.playlists.size)
    }

    @Test
    fun `remote file deleted by the user is recreated from the device`() = runBlocking {
        val remote = FakeRemote()
        val phone = Device(remote, library(playlist("p", "Mix", "a")))
        phone.sync()
        remote.content = null

        val report = phone.sync()

        assertTrue(report.uploaded)
        assertEquals(listOf("a"), remote.library()!!.ids("p"))
        assertEquals(listOf("a"), phone.library.ids("p"))
    }

    @Test
    fun `many rounds of random edits on three devices converge`() = runBlocking {
        val random = java.util.Random(42)
        val remote = FakeRemote()
        val devices = List(3) { Device(remote) }
        var nextSong = 0
        var nextPlaylist = 0
        repeat(60) { round ->
            val device = devices[random.nextInt(devices.size)]
            device.edit { lib ->
                when (random.nextInt(6)) {
                    0 -> lib.with(playlist("pl${nextPlaylist++}", "List $round", "s${nextSong++}", createdAt = round.toLong()))
                    1 -> lib.playlists.randomOrNull(random)?.let { lib.without(it.uid) } ?: lib
                    2, 3 -> lib.playlists.randomOrNull(random)?.let { lib.addTo(it.uid, "s${nextSong++}") } ?: lib
                    4 -> lib.playlists.randomOrNull(random)?.let { p ->
                        p.ids().randomOrNull(random)?.let { lib.removeFrom(p.uid, it) }
                    } ?: lib
                    else -> lib.copy(favorites = lib.favorites + track("s${nextSong++}"))
                }
            }
            if (random.nextBoolean()) {
                device.sync()
            }
        }
        // Two full rounds bring every device to the same state.
        repeat(2) { devices.forEach { it.sync() } }
        devices.forEach { assertTrue(it.library.sameContent(remote.library())) }
        devices.forEach { assertTrue(it.library.sameContent(it.base.base)) }
    }

    private fun <T> List<T>.randomOrNull(random: java.util.Random): T? =
        if (isEmpty()) null else this[random.nextInt(size)]
}
