package org.schabi.newpipe.music.local

import org.schabi.newpipe.music.data.db.LocalFolderEntity
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TrackEntity
import java.util.Locale

/** One folder of a scanned SAF tree, with direct songs and nested subfolders. */
data class LocalFolderNode(
    val rootUri: String,
    val name: String,
    /** Path relative to the tree root; empty for the root itself. */
    val relativePath: String,
    val directTracks: List<TrackEntity>,
    val children: List<LocalFolderNode>
) {
    val key: String
        get() = if (relativePath.isEmpty()) rootUri else "$rootUri|$relativePath"

    /** Every playable song in this folder and all subfolders. */
    val allTracks: List<TrackEntity>
        get() = directTracks + children.flatMap { it.allTracks }

    val trackCount: Int get() = allTracks.size
}

sealed interface FolderTreeEntry {
    data class Folder(val node: LocalFolderNode, val depth: Int) : FolderTreeEntry
    data class Song(
        val track: TrackEntity,
        val depth: Int,
        val folder: LocalFolderNode
    ) : FolderTreeEntry
}

/**
 * Builds the Library > Folders tree from indexed local tracks. Only folders and folders' contents
 * are represented; the actual files stay in the user's SAF tree.
 */
object LocalFolderTree {

    fun build(
        roots: List<LocalFolderEntity>,
        tracks: List<TrackEntity>
    ): List<LocalFolderNode> {
        val byRoot = LinkedHashMap<String, MutableFolder>()
        roots.sortedBy { it.name.lowercase(Locale.ROOT) }.forEach { root ->
            byRoot[root.treeUri] = MutableFolder(root.treeUri, root.name, "")
        }
        tracks.asSequence()
            .filter { it.type == TRACK_TYPE_LOCAL && it.treeUri != null && !it.isMissing }
            .sortedBy { it.title.lowercase(Locale.ROOT) }
            .forEach { track ->
                val root = byRoot[track.treeUri] ?: return@forEach
                var folder = root
                for (segment in pathSegments(track.relativePath)) {
                    folder = folder.children.getOrPut(segment) {
                        MutableFolder(track.treeUri!!, segment, childPath(folder.relativePath, segment))
                    }
                }
                folder.tracks.add(track)
            }
        return byRoot.values.map { it.toNode() }
    }

    /**
     * Flattens the tree for a lazy list. A folder row is always shown; its subfolders and direct
     * songs are shown only while its [key] is in [expandedKeys].
     */
    fun flatten(
        roots: List<LocalFolderNode>,
        expandedKeys: Set<String>
    ): List<FolderTreeEntry> {
        val result = ArrayList<FolderTreeEntry>()
        fun append(node: LocalFolderNode, depth: Int) {
            result.add(FolderTreeEntry.Folder(node, depth))
            if (node.key !in expandedKeys) {
                return
            }
            node.children.forEach { append(it, depth + 1) }
            node.directTracks.forEach { track ->
                result.add(FolderTreeEntry.Song(track, depth + 1, node))
            }
        }
        roots.forEach { append(it, 0) }
        return result
    }

    private fun pathSegments(path: String?): List<String> =
        path.orEmpty()
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }

    private fun childPath(parent: String, segment: String): String =
        if (parent.isEmpty()) segment else "$parent/$segment"

    private class MutableFolder(
        val rootUri: String,
        val name: String,
        val relativePath: String
    ) {
        val tracks = ArrayList<TrackEntity>()
        val children = LinkedHashMap<String, MutableFolder>()

        fun toNode(): LocalFolderNode = LocalFolderNode(
            rootUri = rootUri,
            name = name,
            relativePath = relativePath,
            directTracks = tracks.sortedBy { it.title.lowercase(Locale.ROOT) },
            children = children.values
                .sortedBy { it.name.lowercase(Locale.ROOT) }
                .map { it.toNode() }
        )
    }
}
