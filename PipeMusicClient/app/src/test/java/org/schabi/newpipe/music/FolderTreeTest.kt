package org.schabi.newpipe.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.music.data.db.LocalFolderEntity
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.local.FolderTreeEntry
import org.schabi.newpipe.music.local.LocalFolderTree
import org.schabi.newpipe.music.local.LocalLibraryMetadata

class LocalFolderTreeTest {

    private val tree = "content://tree/root"
    private val roots = listOf(LocalFolderEntity(tree, "Music", addedAt = 1, lastScannedAt = 2))

    private fun track(
        id: Long,
        title: String,
        folder: String,
        missing: Boolean = false
    ) = TrackEntity(
        id = id,
        identity = "local|$id",
        type = TRACK_TYPE_LOCAL,
        title = title,
        artist = "Artist",
        album = "Album",
        durationMs = 1_000,
        mediaUri = "content://tree/root/document/$id",
        sourceUri = "content://tree/root/document/$id",
        treeUri = tree,
        relativePath = folder,
        rootName = "Music",
        isMissing = missing
    )

    @Test
    fun buildsNestedFolderTreeAndKeepsRootTracks() {
        val tracks = listOf(
            track(1, "Root song", ""),
            track(2, "Album song", "Artist/Album")
        )

        val nodes = LocalFolderTree.build(roots, tracks)

        assertEquals(1, nodes.size)
        val root = nodes.single()
        assertEquals("Music", root.name)
        assertEquals(listOf("Root song"), root.directTracks.map { it.title })
        assertEquals(listOf("Artist"), root.children.map { it.name })
        val album = root.children.single().children.single()
        assertEquals("Album", album.name)
        assertEquals("Artist/Album", album.relativePath)
        assertEquals(listOf("Album song"), album.directTracks.map { it.title })
        assertEquals(2, root.trackCount)
        assertEquals(1, album.trackCount)
    }

    @Test
    fun missingFilesAndTracksFromOtherRootsAreNotInTheTree() {
        val tracks = listOf(
            track(1, "Visible", ""),
            track(2, "Missing", "", missing = true),
            track(3, "Other root", "").copy(treeUri = "content://tree/other")
        )

        val root = LocalFolderTree.build(roots, tracks).single()

        assertEquals(listOf("Visible"), root.allTracks.map { it.title })
    }

    @Test
    fun flattenOnlyShowsChildrenOfExpandedFolders() {
        val tracks = listOf(
            track(1, "Root song", ""),
            track(2, "Album song", "Artist/Album")
        )
        val root = LocalFolderTree.build(roots, tracks).single()

        val collapsed = LocalFolderTree.flatten(listOf(root), emptySet())
        assertEquals(1, collapsed.size)
        assertTrue(collapsed.single() is FolderTreeEntry.Folder)

        val rootOpen = LocalFolderTree.flatten(listOf(root), setOf(root.key))
        assertEquals(3, rootOpen.size)
        assertTrue(rootOpen[0] is FolderTreeEntry.Folder)
        assertTrue(rootOpen[1] is FolderTreeEntry.Folder)
        assertTrue(rootOpen[2] is FolderTreeEntry.Song)
        assertEquals(1, (rootOpen[2] as FolderTreeEntry.Song).depth)

        val artist = root.children.single()
        val albumKey = artist.children.single().key
        val allOpen = LocalFolderTree.flatten(
            listOf(root),
            setOf(root.key, artist.key, albumKey)
        )
        val songs = allOpen.filterIsInstance<FolderTreeEntry.Song>()
        assertEquals(listOf("Album song", "Root song"), songs.map { it.track.title })
        assertEquals(listOf(3, 1), songs.map { it.depth })
    }

    @Test
    fun ignoresTraversalSegmentsInStoredFolderPaths() {
        val tracks = listOf(
            track(1, "Odd", "Artist/../Album"),
            track(2, "Dot", "./")
        )

        val root = LocalFolderTree.build(roots, tracks).single()

        assertEquals(listOf("Artist"), root.children.map { it.name })
        assertEquals(listOf("Album"), root.children.single().children.map { it.name })
        assertEquals(listOf("Dot"), root.directTracks.map { it.title })
    }

    @Test
    fun estimatesBitrateFromSizeAndDuration() {
        // 1 MiB over 30 s is roughly 279 kbps.
        assertEquals(279_620, LocalLibraryMetadata.estimateBitrateBps(1_048_576, 30_000))
        assertEquals(0, LocalLibraryMetadata.estimateBitrateBps(0, 30_000))
        assertEquals(0, LocalLibraryMetadata.estimateBitrateBps(1_000, 0))
        assertEquals("flac", LocalLibraryMetadata.extensionOf("Song.FLAC"))
    }
}
