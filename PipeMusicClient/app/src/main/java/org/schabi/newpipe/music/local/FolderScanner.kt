package org.schabi.newpipe.music.local

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.schabi.newpipe.R
import java.util.ArrayDeque
import java.util.Locale

data class ScannedAudio(
    val uri: String,
    val displayName: String,
    val size: Long?,
    val mimeType: String?,
    /** Display name of the folder containing the file. */
    val folderName: String,
    /** Folder path relative to the scanned tree root, empty for files in the root folder. */
    val relativePath: String = "",
    val lastModified: Long = 0L
)

data class ScanSummary(
    val rootName: String,
    val audioCount: Int,
    /** False when the callback stopped the walk before the whole tree was visited. */
    val completed: Boolean
)

/**
 * Recursively walks a SAF tree using [DocumentsContract] queries, which is considerably faster
 * than creating a [androidx.documentfile.provider.DocumentFile] for every entry. Files are only
 * described; their bytes stay where they are.
 */
class FolderScanner(private val context: Context) {

    /**
     * Scans [treeUri] and calls [onAudio] for every audio document. Returning false from the
     * callback stops the scan, which is how cancellation is implemented. The returned summary
     * carries the root display name and whether the walk reached the end.
     */
    fun scan(treeUri: Uri, onAudio: (ScannedAudio) -> Boolean): ScanSummary {
        val resolver = context.contentResolver
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val fallbackName = context.getString(R.string.pm_local_music)
        if (rootId == null) {
            return ScanSummary(fallbackName, 0, completed = true)
        }
        val rootName = documentName(treeUri, rootId)?.takeIf { it.isNotBlank() } ?: fallbackName
        val queue = ArrayDeque<FolderNode>()
        queue.add(FolderNode(rootId, rootName, ""))
        val visited = HashSet<String>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        var audioCount = 0

        while (queue.isNotEmpty()) {
            val folder = queue.removeFirst()
            if (!visited.add(folder.documentId)) {
                continue
            }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                folder.documentId
            )
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1).orEmpty()
                    val mime = cursor.getString(2)
                    val size = if (cursor.isNull(3)) null else cursor.getLong(3)
                    val modified = if (cursor.isNull(4)) 0L else cursor.getLong(4)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val displayName = name.ifBlank { folder.name }
                        val childPath = joinPath(folder.relativePath, displayName)
                        queue.add(FolderNode(childId, displayName, childPath))
                        continue
                    }
                    if (!isAudio(name, mime)) {
                        continue
                    }
                    val documentUri = DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        childId
                    )
                    val item = ScannedAudio(
                        uri = documentUri.toString(),
                        displayName = name,
                        size = size,
                        mimeType = mime,
                        folderName = folder.name,
                        relativePath = folder.relativePath,
                        lastModified = modified
                    )
                    audioCount += 1
                    if (!onAudio(item)) {
                        return ScanSummary(rootName, audioCount, completed = false)
                    }
                }
            }
        }
        return ScanSummary(rootName, audioCount, completed = true)
    }

    private fun documentName(treeUri: Uri, documentId: String): String? {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        return runCatching {
            context.contentResolver.query(
                documentUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun isAudio(name: String, mime: String?): Boolean = isAudioDocument(name, mime)

    private data class FolderNode(
        val documentId: String,
        val name: String,
        val relativePath: String
    )

    companion object {
        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "wma", "ape", "alac",
            "m4b", "mp4", "webm"
        )

        fun isAudioDocument(name: String, mime: String?): Boolean {
            if (mime != null && mime.startsWith("audio/")) {
                return true
            }
            val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return extension in AUDIO_EXTENSIONS
        }

        /** Folder names containing a path separator cannot be represented in [relativePath]. */
        private fun joinPath(parent: String, name: String): String {
            val segment = name.replace('/', '_').replace('\\', '_').trim()
            return if (parent.isEmpty()) segment else "$parent/$segment"
        }
    }
}
