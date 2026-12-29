package org.schabi.newpipe.music.linked

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.util.ServiceHelper
import java.util.concurrent.TimeUnit

/**
 * Refreshes every Banger Bin playlist that is linked to a remote playlist twice a day while the
 * device has network access. The work is periodic and persisted by WorkManager, so it also runs
 * after the app process has been restarted. Manual "Sync now" and sheet saves use the same syncer.
 */
class LinkedPlaylistSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        MusicGraph.init(applicationContext)
        runCatching { ServiceHelper.initServices(applicationContext) }
        return try {
            val summary = MusicGraph.linkedPlaylists.syncAll()
            if (summary.synced == 0 && summary.failed > 0) {
                Result.retry()
            } else {
                Result.success(
                    workDataOf(
                        KEY_SYNCED to summary.synced,
                        KEY_FAILED to summary.failed
                    )
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Linked playlist periodic sync failed (${error.javaClass.simpleName})")
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_NAME = "pipemusic-linked-playlist-sync"
        const val INTERVAL_HOURS = 12L
        const val KEY_SYNCED = "synced"
        const val KEY_FAILED = "failed"
        private const val TAG = "MusicSearch"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<LinkedPlaylistSyncWorker>(
                INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    UNIQUE_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }
    }
}
