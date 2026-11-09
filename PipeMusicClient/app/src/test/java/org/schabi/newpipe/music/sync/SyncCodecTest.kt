package org.schabi.newpipe.music.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncCodecTest {

    @Test
    fun `round trip keeps playlists, order, metadata and favourites`() {
        val original = SyncLibrary(
            playlists = listOf(
                SyncPlaylist(
                    uid = "p2",
                    name = "Late \"night\" / 夜 🎵",
                    createdAt = 20,
                    tracks = listOf(
                        SyncTrack(5, "https://www.bilibili.com/video/BV1x?p=2", "Part 2", "UP", "Album", 61_000, "https://i0.hdslb.com/a.jpg"),
                        track("b")
                    )
                ),
                playlist("p1", "Morning", "a", "c", createdAt = 10)
            ),
            favorites = listOf(track("z"), track("a"))
        )

        val decoded = SyncCodec.decode(SyncCodec.encode(original, 123, "PipeMusic test"))

        assertEquals(original.normalized(), decoded)
        assertEquals(listOf("p1", "p2"), decoded.playlists.map { it.uid })
        val part = decoded.playlists[1].tracks[0]
        assertEquals(5, part.serviceId)
        assertEquals("Part 2", part.title)
        assertEquals("UP", part.artist)
        assertEquals("Album", part.album)
        assertEquals(61_000, part.durationMs)
        assertEquals("https://i0.hdslb.com/a.jpg", part.thumbnailUrl)
        assertEquals("Late \"night\" / 夜 🎵", decoded.playlists[1].name)
    }

    @Test
    fun `encoded file is readable pretty json with format header`() {
        val text = String(SyncCodec.encode(library(playlist("p", "Mix", "a")), 99, "PipeMusic 1.0"))
        assertTrue(text.contains("\"format\": \"pipemusic.library\""))
        assertTrue(text.contains("\"version\": 1"))
        assertTrue(text.contains("\"updatedAt\": 99"))
        assertTrue(text.endsWith("\n"))
        assertTrue(text.lines().size > 10)
    }

    @Test
    fun `unknown fields and explicit nulls are tolerated`() {
        val json = """
            {"format":"pipemusic.library","version":1,"future":{"x":1},
             "playlists":[{"id":"p","name":"N","createdAt":5,"color":"red",
               "tracks":[{"service":0,"url":"u1","title":null,"thumbnail":null,"rating":5}]}],
             "favorites":null}
        """.trimIndent()
        val decoded = SyncCodec.decode(json.toByteArray())
        val t = decoded.playlists.single().tracks.single()
        assertEquals("", t.title)
        assertNull(t.thumbnailUrl)
        assertTrue(decoded.favorites.isEmpty())
    }

    @Test
    fun `malformed entries are skipped and duplicates removed`() {
        val json = """
            {"format":"pipemusic.library","version":1,
             "playlists":[
               {"id":"","name":"no id","tracks":[]},
               "not an object",
               {"id":"p","name":"A","tracks":[
                 {"service":0,"url":"u1","title":"a"},
                 {"service":0,"title":"missing url"},
                 {"url":"u2","title":"missing service"},
                 {"service":0,"url":"u1","title":"dup"},
                 {"service":1,"url":"u1","title":"other service"}]},
               {"id":"p","name":"duplicate playlist","tracks":[]}],
             "favorites":[{"service":0,"url":"f"},{"service":0,"url":"f"}]}
        """.trimIndent()
        val decoded = SyncCodec.decode(json.toByteArray())
        val p = decoded.playlists.single()
        assertEquals("A", p.name)
        assertEquals(listOf("0|u1", "1|u1"), p.trackKeys)
        assertEquals("a", p.tracks[0].title)
        assertEquals(1, decoded.favorites.size)
    }

    @Test(expected = UnsupportedSyncFormatException::class)
    fun `newer format versions are refused`() {
        SyncCodec.decode("""{"format":"pipemusic.library","version":2,"playlists":[]}""".toByteArray())
    }

    @Test(expected = InvalidSyncDataException::class)
    fun `foreign json is refused`() {
        SyncCodec.decode("""{"playlists":[]}""".toByteArray())
    }

    @Test(expected = InvalidSyncDataException::class)
    fun `missing version is refused`() {
        SyncCodec.decode("""{"format":"pipemusic.library","playlists":[]}""".toByteArray())
    }

    @Test(expected = InvalidSyncDataException::class)
    fun `broken json is refused`() {
        SyncCodec.decode("{\"format\":\"pipemusic.library\",".toByteArray())
    }

    @Test
    fun `fingerprint ignores metadata and timestamps but not order or names`() {
        val a = library(playlist("p", "Mix", "a", "b", createdAt = 1))
        val renamedSongs = SyncLibrary(
            listOf(a.playlists[0].copy(createdAt = 99, tracks = a.playlists[0].tracks.map { it.copy(title = "x") }))
        )
        assertTrue(a.sameContent(renamedSongs))
        assertTrue(!a.sameContent(library(playlist("p", "Mix", "b", "a"))))
        assertTrue(!a.sameContent(library(playlist("p", "Other", "a", "b"))))
        assertTrue(!a.sameContent(null))
        assertTrue(library(favorites = listOf("a", "b")).sameContent(library(favorites = listOf("b", "a"))))
    }
}
