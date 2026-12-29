package org.schabi.newpipe.music.discovery

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import org.schabi.newpipe.music.MusicGraph
import java.util.concurrent.TimeUnit

/**
 * Daily background discovery refresh. The periodic pass prefers Wi-Fi and charging. A stale or
 * empty cache is also refreshed when the app opens, and the Home refresh button refreshes on
 * demand; offline passes keep cached remote picks and rebuild local mixes.
 */
class DiscoveryRefreshWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        MusicGraph.init(applicationContext)
        return try {
            MusicGraph.discovery.refresh()
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (runAttemptCount < MAX_RETRIES) {
                Result.retry()
            } else {
                // Local/cached discovery remains usable; do not loop forever on remote failures.
                Result.success()
            }
        }
    }

    companion object {
        private const val PERIODIC_NAME = "pipemusic_discovery_daily"
        private const val INTERVAL_HOURS = 24L
        private const val BACKOFF_SECONDS = 60L
        private const val MAX_RETRIES = 2

        fun schedule(context: Context) {
            runCatching {
                MusicGraph.init(context)
                val manager = WorkManager.getInstance(context)
                val periodic = PeriodicWorkRequestBuilder<DiscoveryRefreshWorker>(
                    INTERVAL_HOURS,
                    TimeUnit.HOURS
                )
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.UNMETERED)
                            .setRequiresCharging(true)
                            .build()
                    )
                    .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        BACKOFF_SECONDS,
                        TimeUnit.SECONDS
                    )
                    .build()
                manager.enqueueUniquePeriodicWork(
                    PERIODIC_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    periodic
                )
            }
        }
    }
}
