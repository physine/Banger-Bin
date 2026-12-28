package org.schabi.newpipe.music.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

data class CommittedDownload(
    /** Absolute app-private path, or a SAF document URI under the persisted tree grant. */
    val mediaUri: String,
    val fileSize: Long,
    val displayName: String
)

/** Where a finished (never re-encoded) staging file is placed. */
interface DownloadDestination {
    suspend fun commit(stagingFile: File): CommittedDownload
}

/** Serialises directory/name resolution and commit so parallel workers cannot collide. */
private val downloadCommitMutex = Mutex()

/**
 * Moves a staging file into the app-private library under `files/music` using the rendered
 * template. Name collisions get a ` (2)`, ` (3)` suffix; the staging bytes are only renamed or
 * copied, never transcoded.
 */
class AppPrivateDownloadDestination(
    private val rootDir: File,
    private val relative: RenderedDownloadPath,
    private val extension: String
) : DownloadDestination {

    override suspend fun commit(stagingFile: File): CommittedDownload = downloadCommitMutex.withLock {
        val root = rootDir.canonicalFile
        val directory = if (relative.directories.isEmpty()) {
            root
        } else {
            File(root, relative.directories.joinToString(File.separator)).canonicalFile
        }
        if (directory != root && !directory.path.startsWith(root.path + File.separator)) {
            throw IOException("download path escaped library root")
        }
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("could not create download directory")
        }
        var index = 1
        var target: File
        while (true) {
            target = File(directory, relative.fileName(extension, index))
            if (!target.exists()) {
                break
            }
            index += 1
            if (index > 10_000) {
                throw IOException("could not find a free download filename")
            }
        }
        if (!stagingFile.renameTo(target)) {
            stagingFile.copyTo(target, overwrite = true)
            stagingFile.delete()
        }
        if (!target.exists() || target.length() == 0L) {
            target.delete()
            throw IOException("download destination is empty")
        }
        CommittedDownload(target.absolutePath, target.length(), target.name)
    }
}

/**
 * Writes a finished staging file into a user-picked SAF tree, creating the template's directory
 * chain and a collision-free display name with [DocumentsContract]. The returned document URI is
 * persisted as the track's media URI and can be played back under the persisted tree grant.
 */
class SafDownloadDestination(
    context: Context,
    private val treeUri: Uri,
    private val relative: RenderedDownloadPath,
    private val extension: String,
    private val mimeType: String?
) : DownloadDestination {

    private val appContext = context.applicationContext

    override suspend fun commit(stagingFile: File): CommittedDownload = downloadCommitMutex.withLock {
        val resolver = appContext.contentResolver
        var parentId = DocumentsContract.getTreeDocumentId(treeUri)
        for (segment in relative.directories) {
            parentId = findDirectory(parentId, segment)
                ?: createDirectory(parentId, segment)
                    ?: throw IOException("could not create download folder")
        }
        val existingNames = children(parentId).map { it.name }.toHashSet()
        var index = 1
        var displayName = relative.fileName(extension, index)
        while (existingNames.any { it.equals(displayName, ignoreCase = true) }) {
            index += 1
            if (index > 10_000) {
                throw IOException("could not find a free download filename")
            }
            displayName = relative.fileName(extension, index)
        }
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        val created = DocumentsContract.createDocument(
            resolver,
            parentUri,
            mimeType?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg",
            displayName
        ) ?: throw IOException("could not create download file")
        val documentId = DocumentsContract.getDocumentId(created)
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        val committedSize = stagingFile.length()
        try {
            val output = resolver.openOutputStream(documentUri, "w")
                ?: throw IOException("could not open download file")
            output.use { target ->
                stagingFile.inputStream().use { source ->
                    source.copyTo(target, DEFAULT_BUFFER_SIZE * 4)
                }
            }
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, documentUri) }
            throw error
        }
        stagingFile.delete()
        CommittedDownload(documentUri.toString(), committedSize, displayName)
    }

    private fun findDirectory(parentId: String, name: String): String? =
        children(parentId).firstOrNull {
            it.isDirectory && it.name.equals(name, ignoreCase = true)
        }?.id

    private fun createDirectory(parentId: String, name: String): String? {
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        val created = DocumentsContract.createDocument(
            appContext.contentResolver,
            parentUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            name
        ) ?: return null
        return DocumentsContract.getDocumentId(created)
    }

    private fun children(parentId: String): List<ChildDocument> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val result = ArrayList<ChildDocument>()
        appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0) ?: continue
                result.add(
                    ChildDocument(
                        id = id,
                        name = cursor.getString(1).orEmpty(),
                        isDirectory = cursor.getString(2) ==
                            DocumentsContract.Document.MIME_TYPE_DIR
                    )
                )
            }
        }
        return result
    }

    private data class ChildDocument(
        val id: String,
        val name: String,
        val isDirectory: Boolean
    )
}
