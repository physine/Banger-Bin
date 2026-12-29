package org.schabi.newpipe.music.stream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.squareup.picasso.Picasso
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.schabi.newpipe.DownloaderImpl
import org.schabi.newpipe.R
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
import org.schabi.newpipe.music.data.db.DOWNLOADING
import org.schabi.newpipe.music.data.db.DOWNLOAD_FAILED
import org.schabi.newpipe.music.data.db.DOWNLOAD_NONE
import org.schabi.newpipe.music.data.db.DOWNLOAD_QUEUED
import org.schabi.newpipe.music.data.db.GenreSource
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.GenreTagMatcher
import org.schabi.newpipe.music.download.AppPrivateDownloadDestination
import org.schabi.newpipe.music.download.DownloadPathTemplate
import org.schabi.newpipe.music.download.DownloadTemplateContext
import org.schabi.newpipe.music.download.SafDownloadDestination
import org.schabi.newpipe.music.quality.StreamQualityMapper
import org.schabi.newpipe.music.ui.MusicMainActivity
import org.schabi.newpipe.util.ServiceHelper
import java.io.File
import java.io.IOException

/**
 * Downloads the audio of a remote song. The streaming URL is resolved inside the worker so that
 * an expired URL from an earlier search result is never reused.
 *
 * The finished bytes are staged under the app-private music directory and then committed, without
 * re-encoding, into either the app library (using the configured audio template and per-playlist /
 * per-channel rule) or a user-picked SAF tree ("ask where to download"). Track state and progress
 * remain on the Track row so the UI only observes Room.
 *
 * A playlist batch is one worker processing its songs sequentially. Starting dozens of foreground
 * workers at once makes Android/WorkManager cancel most of them; one sequential worker also keeps
 * YouTube from being hit by a burst of parallel stream requests. Failures and per-song cancels
 * are recorded per Track and do not stop the rest of the batch.
 */
class AudioDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private sealed interface DownloadOutcome {
        data class Success(val path: String) : DownloadOutcome
        data class Failed(val message: String) : DownloadOutcome
        object Cancelled : DownloadOutcome
    }

    override suspend fun doWork(): Result {
        MusicGraph.init(applicationContext)
        // Re-apply account cookies before resolving the stream. This keeps downloads working
        // when WorkManager restarts the process or the user has just entered a cookie manually.
        runCatching { ServiceHelper.initServices(applicationContext) }

        val batchIds = inputData.getLongArray(KEY_TRACK_IDS)?.toList().orEmpty()
        if (batchIds.isNotEmpty()) {
            createChannel()
            downloadBatch(batchIds)
            // A failed song must not cancel the rest of an appended batch chain.
            return Result.success()
        }

        val trackId = inputData.getLong(KEY_TRACK_ID, -1)
        if (trackId <= 0) {
            return Result.failure()
        }
        createChannel()
        return when (val outcome = downloadTrack(trackId, single = true)) {
            is DownloadOutcome.Success -> Result.success(workDataOf(KEY_PATH to outcome.path))
            is DownloadOutcome.Failed -> Result.failure(workDataOf(KEY_ERROR to outcome.message))
            DownloadOutcome.Cancelled -> Result.success()
        }
    }

    /**
     * Processes a playlist batch in its original order. A song is skipped when the user removed
     * it from the queue, finished downloading it elsewhere, or already has a local file.
     */
    private suspend fun downloadBatch(trackIds: List<Long>) {
        val repository = MusicGraph.repository
        for (trackId in trackIds) {
            if (trackId <= 0) {
                continue
            }
            if (DownloadCancellation.isRequested(trackId)) {
                DownloadCancellation.clear(trackId)
                continue
            }
            if (isStopped) {
                throw CancellationException("batch download stopped")
            }
            val track = repository.getTrack(trackId) ?: continue
            if (repository.hasLocalSource(track)) {
                if (track.downloadState != DOWNLOAD_COMPLETED) {
                    runCatching {
                        repository.setDownloadState(trackId, DOWNLOAD_COMPLETED, 100, null)
                    }
                }
                continue
            }
            if (track.downloadState != DOWNLOAD_QUEUED && track.downloadState != DOWNLOADING) {
                continue
            }
            try {
                downloadTrack(trackId, single = false)
            } catch (cancelled: CancellationException) {
                // WorkManager stopped the whole batch; let it decide whether to rerun it.
                throw cancelled
            } catch (error: Exception) {
                Log.w(
                    TAG,
                    "Batch step failed for track $trackId (${error.javaClass.simpleName})"
                )
            }
        }
    }

    private suspend fun downloadTrack(trackId: Long, single: Boolean): DownloadOutcome {
        val repository = MusicGraph.repository
        val track = repository.getTrack(trackId) ?: return DownloadOutcome.Failed(
            string(R.string.pm_download_error_generic)
        )
        if (track.remoteUrl == null) {
            val message = string(R.string.pm_download_error_no_source)
            withContext(NonCancellable) {
                runCatching {
                    repository.setDownloadState(trackId, DOWNLOAD_FAILED, 0, message)
                }
            }
            return DownloadOutcome.Failed(message)
        }

        val treeUri = inputData.getString(KEY_TREE_URI)?.takeIf { it.isNotBlank() }
        val playlistId = inputData.getLong(KEY_PLAYLIST_ID, -1).takeIf { it > 0 }
        val playlistName = inputData.getString(KEY_PLAYLIST_NAME)?.takeIf { it.isNotBlank() }
        val inputChannel = inputData.getString(KEY_CHANNEL_NAME)?.takeIf { it.isNotBlank() }
        val channelName = inputChannel ?: track.artist.takeIf { it.isNotBlank() }
        val stageDir = File(repository.musicDir, "$STAGING_DIR/$trackId")
        val notificationId = if (single) notificationId(trackId) else BATCH_NOTIFICATION_ID

        showForeground(track, string(R.string.pm_download_preparing), notificationId)

        return try {
            repository.setDownloadState(trackId, DOWNLOAD_QUEUED, 0, null)
            checkCancelled(trackId)
            if (stageDir.exists() && !stageDir.deleteRecursively()) {
                throw IOException("could not clear staging directory")
            }
            if (!stageDir.mkdirs()) {
                throw IOException("could not create staging directory")
            }
            val resolver = AudioStreamResolver(applicationContext)
            val info = withContext(Dispatchers.IO) {
                resolver.loadInfo(track.serviceId, track.remoteUrl)
            }
            val genreHints = GenreTagMatcher.fromTags(info.tags)
            if (genreHints.isNotEmpty()) {
                runCatching {
                    MusicGraph.tracks.attachAutoGenres(
                        trackId,
                        genreHints,
                        GenreSource.EXTRACTOR,
                        0.6f
                    )
                }
            }
            checkCancelled(trackId)
            val stream = resolver.pickDownloadStream(info, MusicGraph.preferences.downloadQuality.value)
                ?: throw IOException(string(R.string.pm_download_error_no_audio))

            repository.setDownloadState(trackId, DOWNLOADING, 0, null)
            val extension = DownloadPathTemplate.sanitizeExtension(stream.suffix)
            val stageFile = File(stageDir, "audio.$extension")

            when {
                stream.sabrStream != null -> {
                    withContext(Dispatchers.IO) {
                        var lastUpdate = 0L
                        SabrAudioDownloader(
                            File(applicationContext.cacheDir, "music-sabr/${track.id}"),
                            { DownloadCancellation.isRequested(trackId) || isStopped }
                        ) { progress ->
                            val now = System.currentTimeMillis()
                            if (now - lastUpdate > 500) {
                                lastUpdate = now
                                runBlocking {
                                    if (!DownloadCancellation.isRequested(trackId) && !isStopped) {
                                        repository.setDownloadState(
                                            trackId,
                                            DOWNLOADING,
                                            progress,
                                            null
                                        )
                                    }
                                }
                            }
                        }.download(stream.sabrStream, stageFile)
                    }
                    checkCancelled(trackId)
                }

                stream.isHls -> {
                    withContext(Dispatchers.IO) { downloadHlsFile(stream, stageFile) }
                    checkCancelled(trackId)
                }

                else -> {
                    val temp = File(stageDir, "source.$extension.part")
                    withContext(Dispatchers.IO) { download(stream, temp, trackId) }
                    checkCancelled(trackId)
                    withContext(Dispatchers.IO) {
                        if (stream.needsAudioExtraction) {
                            extractAudio(temp, stageFile)
                        } else if (!temp.renameTo(stageFile)) {
                            temp.copyTo(stageFile, overwrite = true)
                            temp.delete()
                        }
                    }
                }
            }

            checkCancelled(trackId)
            if (!stageFile.exists() || stageFile.length() == 0L) {
                throw IOException(string(R.string.pm_download_error_empty))
            }

            repository.setDownloadState(trackId, DOWNLOADING, 99, null)
            val artwork = withContext(Dispatchers.IO) { downloadArtwork(track) }
            checkCancelled(trackId)

            val template = MusicGraph.preferences.resolveAudioTemplate(
                playlistId = playlistId,
                playlistName = playlistName,
                channelName = channelName
            )
            val rendered = DownloadPathTemplate.render(
                template,
                DownloadTemplateContext(
                    source = StreamQualityMapper.sourceOf(track.serviceId).folderName,
                    artist = track.artist,
                    album = track.album,
                    title = track.title,
                    playlist = playlistName.orEmpty(),
                    channel = channelName.orEmpty()
                )
            )
            val destination = if (treeUri != null) {
                SafDownloadDestination(
                    context = applicationContext,
                    treeUri = Uri.parse(treeUri),
                    relative = rendered,
                    extension = extension,
                    mimeType = stream.mimeType
                )
            } else {
                AppPrivateDownloadDestination(
                    rootDir = repository.musicDir,
                    relative = rendered,
                    extension = extension
                )
            }
            val committed = withContext(Dispatchers.IO) { destination.commit(stageFile) }
            stageDir.deleteRecursively()
            repository.completeDownload(
                trackId,
                committed.mediaUri,
                committed.fileSize,
                stream.mimeType,
                artwork,
                bitrateBps = stream.bitrateBps
            )
            DownloadCancellation.clear(trackId)
            if (single) {
                runCatching {
                    notifyFinished(track, string(R.string.pm_download_complete))
                }
            }
            DownloadOutcome.Success(committed.mediaUri)
        } catch (cancelled: CancellationException) {
            val userCancelled = DownloadCancellation.isRequested(trackId)
            withContext(NonCancellable) {
                runCatching { stageDir.deleteRecursively() }
                DownloadCancellation.clear(trackId)
                runCatching {
                    repository.setDownloadState(
                        trackId,
                        if (userCancelled) DOWNLOAD_NONE else DOWNLOAD_QUEUED,
                        0,
                        null
                    )
                }.onFailure {
                    Log.w(
                        TAG,
                        "Could not reset download state for track $trackId (${it.javaClass.simpleName})"
                    )
                }
            }
            if (userCancelled) {
                return DownloadOutcome.Cancelled
            }
            throw cancelled
        } catch (error: Exception) {
            val message = friendlyError(error)
            withContext(NonCancellable) {
                runCatching { stageDir.deleteRecursively() }
                DownloadCancellation.clear(trackId)
                runCatching {
                    repository.setDownloadState(trackId, DOWNLOAD_FAILED, 0, message)
                }.onFailure {
                    Log.w(
                        TAG,
                        "Could not mark track $trackId as failed (${it.javaClass.simpleName})"
                    )
                }
                if (single) {
                    runCatching {
                        notifyFinished(
                            track,
                            string(R.string.pm_download_failed_notification, message)
                        )
                    }
                }
            }
            Log.w(TAG, "Download failed for track $trackId (${error.javaClass.simpleName})")
            return DownloadOutcome.Failed(
                error.message ?: string(R.string.pm_download_error_generic)
            )
        }
    }

    private fun checkCancelled(trackId: Long) {
        if (DownloadCancellation.isRequested(trackId)) {
            throw CancellationException("download cancelled")
        }
        if (isStopped) {
            throw CancellationException("worker stopped")
        }
    }

    private suspend fun showForeground(track: TrackEntity, text: String, notificationId: Int) {
        try {
            setForeground(foregroundInfo(track, 0, text, notificationId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // A foreground notification is best-effort; the download itself still runs.
            Log.w(
                TAG,
                "Foreground notification unavailable for track ${track.id} " +
                    "(${error.javaClass.simpleName})"
            )
        }
    }

    private fun string(resId: Int, vararg args: Any): String =
        org.schabi.newpipe.music.data.MusicLocale.localized(applicationContext)
            .getString(resId, *args)

    private suspend fun download(stream: DownloadableStream, temp: File, trackId: Long) =
        withContext(Dispatchers.IO) {
            val client = DownloaderImpl.getInstance().client
            val requestBuilder = Request.Builder()
                .url(stream.url)
                .header(
                    "User-Agent",
                    stream.headers["User-Agent"] ?: DownloaderImpl.USER_AGENT
                )
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=0-")
            stream.headers.forEach { (key, value) ->
                if (key != "User-Agent" && key != "Accept-Encoding" && key != "Range") {
                    requestBuilder.header(key, value)
                }
            }
            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}")
                }
                val body = response.body
                    ?: throw IOException(string(R.string.pm_download_error_generic))
                val total = body.contentLength()
                var copied = 0L
                var lastUpdate = 0L
                body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkCancelled(trackId)
                            val read = input.read(buffer)
                            if (read < 0) {
                                break
                            }
                            output.write(buffer, 0, read)
                            copied += read
                            val now = System.currentTimeMillis()
                            if (now - lastUpdate > 500) {
                                lastUpdate = now
                                val progress = if (total > 0) {
                                    (copied * 100 / total).toInt().coerceIn(0, 99)
                                } else {
                                    0
                                }
                                MusicGraph.repository.setDownloadState(
                                    trackId,
                                    DOWNLOADING,
                                    progress,
                                    null
                                )
                            }
                        }
                    }
                }
                val progress = if (total > 0) {
                    (copied * 100 / total).toInt().coerceIn(0, 99)
                } else {
                    0
                }
                MusicGraph.repository.setDownloadState(trackId, DOWNLOADING, progress, null)
            }
        }

    private fun downloadHlsFile(stream: DownloadableStream, output: File) {
        if (output.exists()) {
            output.delete()
        }
        val headerText = stream.headers
            .filterKeys { it != "Range" && it != "Accept-Encoding" }
            .entries
            .joinToString("\r\n") { (key, value) -> "$key: $value" }
        val arguments = ArrayList<String>()
        arguments.add("-y")
        if (headerText.isNotBlank()) {
            arguments.add("-headers")
            arguments.add(headerText)
        }
        arguments.add("-i")
        arguments.add(stream.url)
        arguments.add("-vn")
        arguments.add("-c:a")
        arguments.add("copy")
        arguments.add(output.absolutePath)
        val session = FFmpegKit.executeWithArguments(arguments.toTypedArray())
        if (!ReturnCode.isSuccess(session.returnCode) || !output.exists() || output.length() == 0L) {
            output.delete()
            throw IOException(string(R.string.pm_download_error_hls))
        }
    }

    private fun extractAudio(temp: File, target: File): File {
        if (target.exists()) {
            target.delete()
        }
        val session = FFmpegKit.executeWithArguments(
            arrayOf(
                "-y",
                "-i", temp.absolutePath,
                "-vn",
                "-c:a", "copy",
                target.absolutePath
            )
        )
        return if (ReturnCode.isSuccess(session.returnCode) && target.exists()) {
            temp.delete()
            target
        } else {
            val fallback = File(target.absolutePath)
            if (fallback.exists()) {
                fallback.delete()
            }
            if (temp.renameTo(fallback)) {
                fallback
            } else {
                temp.copyTo(fallback, overwrite = true)
                temp.delete()
                fallback
            }
        }
    }

    private fun downloadArtwork(track: TrackEntity): String? {
        val url = track.thumbnailUrl ?: track.artworkUri ?: return null
        if (!url.startsWith("http")) {
            return null
        }
        val bitmap = runCatching {
            Picasso.get().load(url).resize(512, 512).centerCrop().get()
        }.getOrNull() ?: return null
        val file = File(MusicGraph.repository.artworkDir, "art_${track.id}.jpg")
        return runCatching {
            file.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)
            }
            file.absolutePath
        }.getOrNull()
    }

    private fun friendlyError(error: Throwable): String {
        val text = error.message.orEmpty()
        return when {
            error is SecurityException ->
                string(R.string.pm_download_error_no_permission)
            error is org.schabi.newpipe.extractor.exceptions.AntiBotException ||
                text.contains("not a bot", true) ->
                string(R.string.pm_player_error_antibot)
            error is org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException ->
                string(R.string.pm_player_error_unavailable)
            text.contains("Bilibili", true) ->
                string(R.string.pm_player_error_bilibili)
            text.contains("Unable to resolve host", true) ||
                text.contains("timeout", true) ->
                string(R.string.pm_download_error_network)
            text.isNotBlank() -> text
            else -> string(R.string.pm_download_error_generic)
        }
    }

    private fun createChannel() = createChannel(applicationContext)

    private fun foregroundInfo(
        track: TrackEntity,
        progress: Int,
        text: String,
        notificationId: Int
    ): ForegroundInfo {
        val intent = Intent(applicationContext, MusicMainActivity::class.java)
        val pending = PendingIntent.getActivity(
            applicationContext,
            400,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(track.title)
            .setContentText(text)
            .setContentIntent(pending)
            .setOnlyAlertOnce(true)
            .setOngoing(progress < 100)
            .setProgress(100, progress, progress <= 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun notifyFinished(track: TrackEntity, text: String) {
        val intent = Intent(applicationContext, MusicMainActivity::class.java)
        val pending = PendingIntent.getActivity(
            applicationContext,
            401,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(track.title)
            .setContentText(text)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.notify(notificationId(track.id), notification)
    }

    private fun notificationId(trackId: Long): Int = 4400 + (trackId % 100).toInt()

    companion object {
        const val KEY_TRACK_ID = "track_id"
        const val KEY_TRACK_IDS = "track_ids"
        const val KEY_PATH = "path"
        const val KEY_ERROR = "error"
        const val KEY_TREE_URI = "download_tree_uri"
        const val KEY_PLAYLIST_ID = "download_playlist_id"
        const val KEY_PLAYLIST_NAME = "download_playlist_name"
        const val KEY_CHANNEL_NAME = "download_channel_name"
        const val STAGING_DIR = ".staging"

        /** Shared with [PartsMergeWorker], which also writes into the library. */
        const val CHANNEL_ID = "music_download"

        private const val BATCH_WORK_NAME = "pipemusic-download-batch"
        private const val BATCH_NOTIFICATION_ID = 4399
        private const val TAG = "MusicDownload"

        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val localized = org.schabi.newpipe.music.data.MusicLocale.localized(context)
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        localized.getString(R.string.pm_download_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = localized.getString(R.string.pm_download_channel_desc)
                    }
                )
            }
        }

        fun workName(trackId: Long): String = "pipemusic-download-$trackId"

        fun workTag(trackId: Long): String = "pipemusic-track-$trackId"

        fun enqueue(
            context: Context,
            trackId: Long,
            treeUri: String? = null,
            playlistId: Long? = null,
            playlistName: String? = null,
            channelName: String? = null
        ) {
            DownloadCancellation.clear(trackId)
            val data = Data.Builder()
                .putLong(KEY_TRACK_ID, trackId)
            treeUri?.takeIf { it.isNotBlank() }?.let { data.putString(KEY_TREE_URI, it) }
            playlistId?.takeIf { it > 0 }?.let { data.putLong(KEY_PLAYLIST_ID, it) }
            playlistName?.takeIf { it.isNotBlank() }?.let { data.putString(KEY_PLAYLIST_NAME, it) }
            channelName?.takeIf { it.isNotBlank() }?.let { data.putString(KEY_CHANNEL_NAME, it) }
            val request = OneTimeWorkRequestBuilder<AudioDownloadWorker>()
                .setInputData(data.build())
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .addTag(workTag(trackId))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(trackId),
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        /**
         * Queues a whole playlist as one sequential worker. Requests are appended to a unique
         * chain, so two playlists picked back to back never run dozens of foreground workers at
         * the same time.
         */
        fun enqueueBatch(
            context: Context,
            trackIds: List<Long>,
            treeUri: String? = null,
            playlistId: Long? = null,
            playlistName: String? = null
        ) {
            val ids = trackIds.filter { it > 0 }.distinct()
            if (ids.isEmpty()) {
                return
            }
            ids.forEach { DownloadCancellation.clear(it) }
            val data = Data.Builder()
                .putLongArray(KEY_TRACK_IDS, ids.toLongArray())
            treeUri?.takeIf { it.isNotBlank() }?.let { data.putString(KEY_TREE_URI, it) }
            playlistId?.takeIf { it > 0 }?.let { data.putLong(KEY_PLAYLIST_ID, it) }
            playlistName?.takeIf { it.isNotBlank() }?.let { data.putString(KEY_PLAYLIST_NAME, it) }
            val builder = OneTimeWorkRequestBuilder<AudioDownloadWorker>()
                .setInputData(data.build())
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
            ids.forEach { builder.addTag(workTag(it)) }
            WorkManager.getInstance(context).enqueueUniqueWork(
                BATCH_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                builder.build()
            )
        }

        fun cancel(context: Context, trackId: Long) {
            // Batch workers check this marker; single-song workers are also stopped by WorkManager.
            DownloadCancellation.request(trackId)
            WorkManager.getInstance(context).cancelUniqueWork(workName(trackId))
        }

        /**
         * Resets Track rows whose queued/downloading WorkManager work no longer exists (for
         * example after a process kill or an older build left rows behind). Runs when the music
         * screen is opened, before the user can trust a stale "Downloading 0%" row.
         */
        suspend fun reconcileActiveDownloads(context: Context) {
            MusicGraph.init(context)
            val repository = MusicGraph.repository
            val active = repository.activeDownloadTracks()
            if (active.isEmpty()) {
                return
            }
            val workManager = WorkManager.getInstance(context)
            val interrupted = org.schabi.newpipe.music.data.MusicLocale.localized(context)
                .getString(R.string.pm_download_error_interrupted)
            for (track in active) {
                val infos = runCatching {
                    withContext(Dispatchers.IO) {
                        workManager.getWorkInfosByTag(workTag(track.id)).get()
                    }
                }.getOrNull() ?: continue
                val hasActiveWork = infos.any { info ->
                    info.state == WorkInfo.State.ENQUEUED ||
                        info.state == WorkInfo.State.RUNNING ||
                        info.state == WorkInfo.State.BLOCKED
                }
                if (hasActiveWork) {
                    continue
                }
                val hasLocalFile = repository.hasLocalSource(track)
                runCatching {
                    repository.setDownloadState(
                        track.id,
                        if (hasLocalFile) DOWNLOAD_COMPLETED else DOWNLOAD_FAILED,
                        if (hasLocalFile) 100 else 0,
                        if (hasLocalFile) null else interrupted
                    )
                }.onFailure {
                    Log.w(
                        TAG,
                        "Could not reconcile download ${track.id} (${it.javaClass.simpleName})"
                    )
                }
            }
        }
    }
}
