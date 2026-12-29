package org.schabi.newpipe.music.local

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.R
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.GenreNames
import org.schabi.newpipe.music.ui.MusicMainActivity
import java.io.File
import java.security.MessageDigest

/**
 * Indexes audio documents from a user-granted SAF folder (or a single document) in place. Audio
 * bytes are never copied into app storage; only metadata, a small cached artwork file and the
 * document URI are stored. A folder rescan is incremental and marks files not seen in a complete
 * scan as missing while keeping their rows, playlists, favourites and play statistics.
 */
class LocalImportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        MusicGraph.init(applicationContext)
        ImportStatus.begin()
        createChannel()
        runCatching {
            setForeground(foregroundInfo(0, 0, string(R.string.pm_import_scanning), true))
        }

        val documentUri = inputData.getString(KEY_DOCUMENT_URI)?.let(Uri::parse)
        val treeUri = inputData.getString(KEY_TREE_URI)?.let(Uri::parse)

        return try {
            when {
                treeUri != null -> scanTree(treeUri)
                documentUri != null -> scanSingle(documentUri)
                else -> fail(string(R.string.pm_import_error_no_folder))
            }
        } catch (cancelled: CancellationException) {
            ImportStatus.finish(string(R.string.pm_scan_cancelled))
            throw cancelled
        } catch (error: Exception) {
            val message = error.message ?: string(R.string.pm_scan_failed)
            ImportStatus.finish(message)
            Result.failure(workDataOf(KEY_ERROR to message))
        }
    }

    private suspend fun scanTree(treeUri: Uri): Result {
        val tree = treeUri.toString()
        val files = ArrayList<ScannedAudio>()
        val summary = withContext(Dispatchers.IO) {
            try {
                FolderScanner(applicationContext).scan(treeUri) { item ->
                    if (isStopped) {
                        false
                    } else {
                        files.add(item)
                        true
                    }
                }
            } catch (error: SecurityException) {
                throw IllegalStateException(string(R.string.pm_import_error_no_permission), error)
            }
        }
        if (!summary.completed) {
            throw CancellationException("scan cancelled")
        }
        val scanToken = withContext(Dispatchers.IO) {
            MusicGraph.repository.beginLocalScan(tree, summary.rootName)
        }
        ImportStatus.update { it.copy(total = files.size) }

        var added = 0
        var updated = 0
        var skipped = 0
        var failed = 0

        files.forEachIndexed { index, item ->
            if (isStopped) {
                throw CancellationException("scan cancelled")
            }
            ImportStatus.update { it.copy(current = index + 1, currentName = item.displayName) }
            val existing = withContext(Dispatchers.IO) {
                MusicGraph.repository.findBySourceUri(item.uri)
            }
            when {
                existing == null -> {
                    if (withContext(Dispatchers.IO) {
                            insertInPlace(item, tree, summary.rootName, scanToken)
                        }
                    ) {
                        added += 1
                    } else {
                        failed += 1
                    }
                }

                existing.type != TRACK_TYPE_LOCAL -> skipped += 1

                unchanged(existing, item, tree, summary.rootName) -> {
                    withContext(Dispatchers.IO) {
                        MusicGraph.repository.markLocalTrackSeen(existing.id, scanToken)
                    }
                    skipped += 1
                }

                withContext(Dispatchers.IO) {
                    updateInPlace(
                        existing,
                        item,
                        tree,
                        summary.rootName,
                        scanToken
                    )
                } -> updated += 1

                else -> failed += 1
            }
            ImportStatus.update {
                it.copy(added = added, updated = updated, skipped = skipped, failed = failed)
            }
            setProgress(
                workDataOf(
                    KEY_DONE to index + 1,
                    KEY_TOTAL to files.size,
                    KEY_ADDED to added
                )
            )
            if ((index + 1) % 5 == 0 || index == files.lastIndex) {
                refreshForeground(
                    index + 1,
                    files.size,
                    item.displayName
                )
            }
        }

        val missing = withContext(Dispatchers.IO) {
            MusicGraph.repository.finishLocalScan(tree, scanToken)
        }
        ImportStatus.update { it.copy(missing = missing, running = false, finished = true) }
        return Result.success(
            workDataOf(
                KEY_ADDED to added,
                KEY_UPDATED to updated,
                KEY_SKIPPED to skipped,
                KEY_MISSING to missing,
                KEY_FAILED to failed
            )
        )
    }

    private suspend fun scanSingle(uri: Uri): Result {
        val item = withContext(Dispatchers.IO) { readDocumentInfo(uri) }
            ?: return fail(string(R.string.pm_import_error_no_file))
        ImportStatus.update {
            it.copy(total = 1, current = 1, currentName = item.displayName)
        }
        val existing = withContext(Dispatchers.IO) {
            MusicGraph.repository.findBySourceUri(item.uri)
        }
        val fallbackAlbum = string(R.string.pm_local_music)
        val added: Int
        val updated: Int
        val skipped: Int
        when {
            existing == null -> {
                val ok = withContext(Dispatchers.IO) {
                    insertInPlace(item, null, null, 0L, fallbackAlbum)
                }
                added = if (ok) 1 else 0
                updated = 0
                skipped = 0
            }

            existing.type != TRACK_TYPE_LOCAL -> {
                added = 0
                updated = 0
                skipped = 1
            }

            unchanged(existing, item, null, null) -> {
                added = 0
                updated = 0
                skipped = 1
            }

            else -> {
                val ok = withContext(Dispatchers.IO) {
                    updateInPlace(existing, item, null, null, 0L, fallbackAlbum)
                }
                added = 0
                updated = if (ok) 1 else 0
                skipped = 0
            }
        }
        val failed = if (added == 0 && updated == 0 && skipped == 0) 1 else 0
        ImportStatus.update {
            it.copy(
                added = added,
                updated = updated,
                skipped = skipped,
                failed = failed,
                running = false,
                finished = true
            )
        }
        return if (failed > 0) {
            val message = string(R.string.pm_scan_failed)
            ImportStatus.finish(message)
            Result.failure(workDataOf(KEY_ERROR to message))
        } else {
            Result.success(
                workDataOf(
                    KEY_ADDED to added,
                    KEY_UPDATED to updated,
                    KEY_SKIPPED to skipped,
                    KEY_FAILED to 0
                )
            )
        }
    }

    private fun readDocumentInfo(uri: Uri): ScannedAudio? {
        val resolver = applicationContext.contentResolver
        var displayName: String? = null
        var size: Long? = null
        var modified = 0L
        // OpenableColumns are supported by every document provider; LAST_MODIFIED is queried
        // separately so a provider that rejects that column does not hide the display name/size.
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    displayName = cursor.getString(0)
                    if (!cursor.isNull(1)) {
                        size = cursor.getLong(1)
                    }
                }
            }
        }
        runCatching {
            resolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    modified = cursor.getLong(0)
                }
            }
        }
        val name = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: return null
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        if (!FolderScanner.isAudioDocument(name, mime)) {
            return null
        }
        return ScannedAudio(
            uri = uri.toString(),
            displayName = name,
            size = size,
            mimeType = mime,
            folderName = "",
            relativePath = "",
            lastModified = modified
        )
    }

    /**
     * True when the indexed row already points at the same document with the same size and
     * modification time. Rows copied by older versions have an app-private media path and are
     * migrated to the in-place document by [updateInPlace] instead.
     */
    private fun unchanged(
        existing: TrackEntity,
        item: ScannedAudio,
        treeUri: String?,
        rootName: String?
    ): Boolean {
        if (existing.mediaUri != item.uri) {
            return false
        }
        if (treeUri != null) {
            if (existing.treeUri != treeUri ||
                existing.rootName != rootName ||
                existing.relativePath.orEmpty() != item.relativePath
            ) {
                return false
            }
        }
        return existing.fileSize == (item.size ?: 0L) &&
            existing.sourceModifiedAt == item.lastModified &&
            (item.mimeType == null || existing.mimeType == item.mimeType)
    }

    private suspend fun insertInPlace(
        item: ScannedAudio,
        treeUri: String?,
        rootName: String?,
        scanToken: Long,
        fallbackAlbumOverride: String? = null
    ): Boolean {
        val prepared = prepare(item, rootName, null, fallbackAlbumOverride)
        val id = try {
            MusicGraph.repository.insertLocalTrack(
                prepared.toTrack(item, treeUri, rootName, scanToken)
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            -1L
        }
        return if (id > 0) {
            runCatching { MusicGraph.tracks.replaceEmbeddedGenres(id, prepared.genres) }
            true
        } else {
            prepared.newArtworkPath?.let { runCatching { File(it).delete() } }
            false
        }
    }

    private suspend fun updateInPlace(
        existing: TrackEntity,
        item: ScannedAudio,
        treeUri: String?,
        rootName: String?,
        scanToken: Long,
        fallbackAlbumOverride: String? = null
    ): Boolean {
        val prepared = prepare(item, rootName, existing.artworkUri, fallbackAlbumOverride)
        val keepTree = treeUri ?: existing.treeUri
        val keepRoot = rootName ?: existing.rootName
        val keepPath = if (treeUri != null) item.relativePath else existing.relativePath
        val keepScanToken = if (treeUri != null) scanToken else existing.lastScannedAt
        val updated = prepared.toTrack(item, keepTree, keepRoot, keepScanToken)
            .copy(
                id = existing.id,
                identity = existing.identity,
                type = existing.type,
                addedAt = existing.addedAt,
                lastPlayedAt = existing.lastPlayedAt,
                playCount = existing.playCount,
                isFavorite = existing.isFavorite,
                downloadState = existing.downloadState,
                downloadProgress = existing.downloadProgress,
                downloadError = existing.downloadError,
                sourceUri = existing.sourceUri ?: item.uri,
                serviceId = existing.serviceId,
                thumbnailUrl = existing.thumbnailUrl,
                relativePath = keepPath
            )
        return try {
            MusicGraph.repository.replaceLocalTrack(existing, updated)
            runCatching { MusicGraph.tracks.replaceEmbeddedGenres(existing.id, prepared.genres) }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (prepared.newArtworkPath != existing.artworkUri) {
                prepared.newArtworkPath?.let { runCatching { File(it).delete() } }
            }
            false
        }
    }

    private fun prepare(
        item: ScannedAudio,
        rootName: String?,
        existingArtwork: String?,
        fallbackAlbumOverride: String? = null
    ): PreparedLocal {
        val fallbackTitle = item.displayName.substringBeforeLast('.')
            .ifBlank { string(R.string.pm_untitled_song) }
        val folderAlbum = fallbackAlbumOverride
            ?: item.folderName.ifBlank { rootName.orEmpty() }
            .ifBlank { string(R.string.pm_local_music) }
        val metadata = AudioMetadataReader.read(
            applicationContext,
            Uri.parse(item.uri),
            fallbackTitle = fallbackTitle,
            fallbackAlbum = folderAlbum,
            fallbackArtist = string(R.string.pm_unknown_artist)
        )
        val bits = metadata.bitrateBps.takeIf { it > 0 }
            ?: LocalLibraryMetadata.estimateBitrateBps(item.size ?: 0L, metadata.durationMs)
        val newArtwork = saveArtwork(item.uri, metadata.artwork)
        val artwork = newArtwork ?: existingArtwork
        return PreparedLocal(
            title = metadata.title ?: fallbackTitle,
            artist = metadata.artist ?: string(R.string.pm_unknown_artist),
            album = metadata.album ?: folderAlbum,
            durationMs = metadata.durationMs,
            artworkUri = artwork,
            bitrateBps = bits,
            fileSize = item.size ?: 0L,
            mimeType = item.mimeType,
            newArtworkPath = newArtwork,
            genres = GenreNames.parse(metadata.genre),
            year = metadata.year
        )
    }

    private fun PreparedLocal.toTrack(
        item: ScannedAudio,
        treeUri: String?,
        rootName: String?,
        scanToken: Long
    ): TrackEntity = TrackEntity(
        identity = "local|${item.uri}",
        type = TRACK_TYPE_LOCAL,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUri = artworkUri,
        mediaUri = item.uri,
        sourceUri = item.uri,
        mimeType = mimeType,
        fileSize = fileSize,
        addedAt = System.currentTimeMillis(),
        treeUri = treeUri,
        relativePath = item.relativePath,
        rootName = rootName,
        bitrateBps = bitrateBps,
        isMissing = false,
        sourceModifiedAt = item.lastModified,
        lastScannedAt = scanToken,
        year = year
    )

    private fun saveArtwork(sourceUri: String, bytes: ByteArray?): String? {
        if (bytes == null || !AudioMetadataReader.isValidImage(bytes)) {
            return null
        }
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-1").digest(sourceUri.toByteArray())
            val hash = digest.take(10).joinToString("") { "%02x".format(it) }
            val file = File(MusicGraph.repository.artworkDir, "art_local_$hash.jpg")
            file.writeBytes(bytes)
            file.absolutePath
        }.getOrNull()
    }

    private suspend fun refreshForeground(current: Int, total: Int, name: String) {
        runCatching {
            setForeground(
                foregroundInfo(current, total, name, indeterminate = false)
            )
        }
    }

    private fun string(resId: Int): String =
        org.schabi.newpipe.music.data.MusicLocale.localized(applicationContext)
            .getString(resId)

    private fun fail(message: String): Result {
        ImportStatus.finish(message)
        return Result.failure(workDataOf(KEY_ERROR to message))
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    string(R.string.pm_import_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = string(R.string.pm_import_channel_desc)
                }
            )
        }
    }

    private fun foregroundInfo(
        current: Int,
        total: Int,
        text: String,
        indeterminate: Boolean
    ): ForegroundInfo {
        val intent = Intent(applicationContext, MusicMainActivity::class.java)
        val pending = PendingIntent.getActivity(
            applicationContext,
            300,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(string(R.string.pm_import_notification_title))
            .setContentText(text)
            .setContentIntent(pending)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(if (total > 0) total else 100, current, indeterminate || total == 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private data class PreparedLocal(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val artworkUri: String?,
        val bitrateBps: Int,
        val fileSize: Long,
        val mimeType: String?,
        val newArtworkPath: String?,
        val genres: List<String>,
        val year: Int?
    )

    companion object {
        const val UNIQUE_NAME = "pipemusic-local-import"
        const val KEY_TREE_URI = "tree_uri"
        const val KEY_DOCUMENT_URI = "document_uri"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_ADDED = "added"
        const val KEY_UPDATED = "updated"
        const val KEY_SKIPPED = "skipped"
        const val KEY_MISSING = "missing"
        const val KEY_FAILED = "failed"
        const val KEY_ERROR = "error"

        private const val CHANNEL_ID = "music_import"
        private const val NOTIFICATION_ID = 4301
    }
}
