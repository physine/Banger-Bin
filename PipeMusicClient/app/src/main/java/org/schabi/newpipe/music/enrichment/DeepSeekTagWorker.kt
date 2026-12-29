package org.schabi.newpipe.music.enrichment

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.data.db.MetadataEnrichmentCacheEntity
import org.schabi.newpipe.music.data.library.TrackEnrichment
import java.util.concurrent.TimeUnit

/**
 * DeepSeek text-metadata enrichment worker.
 *
 * It processes pending tracks in batches of [DeepSeekInputMapper.BATCH_SIZE], reuses cached
 * results instead of paying twice, applies queued local skip rules, and writes validated output
 * through [org.schabi.newpipe.music.data.library.TrackRepository.applyDeepSeekEnrichments].
 * Missing/offline results stay pending for a later scheduled run. The worker never logs the API
 * key and never sends audio or file paths.
 */
class DeepSeekTagWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        MusicGraph.init(applicationContext)
        val prefs = MusicGraph.preferences
        if (!prefs.deepseekEnabled.value) {
            return Result.success()
        }
        if (!MusicGraph.deepseekKeys.hasKey()) {
            prefs.setDeepseekLastError("DeepSeek API key is not saved")
            return Result.success()
        }
        return try {
            RUN_MUTEX.withLock { runEnrichment() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: DeepSeekRetryableException) {
            prefs.setDeepseekLastError(e.message ?: "DeepSeek network error")
            Log.w(TAG, "DeepSeek batch will be retried (${e.javaClass.simpleName})")
            Result.retry()
        } catch (e: DeepSeekPermanentException) {
            prefs.setDeepseekLastError(e.message ?: "DeepSeek request failed")
            Log.w(TAG, "DeepSeek request failed (HTTP ${e.statusCode})")
            Result.failure()
        } catch (e: DeepSeekProtocolException) {
            prefs.setDeepseekLastError(e.message ?: "DeepSeek response was invalid")
            Log.w(TAG, "DeepSeek response was invalid (${e.javaClass.simpleName})")
            Result.failure()
        } catch (e: Exception) {
            prefs.setDeepseekLastError("DeepSeek enrichment failed")
            Log.w(TAG, "DeepSeek enrichment failed (${e.javaClass.simpleName})")
            Result.retry()
        }
    }

    private suspend fun runEnrichment(): Result {
        val prefs = MusicGraph.preferences
        val db = MusicGraph.database
        val trackDao = db.trackDao()
        val genreDao = db.genreDao()
        val cacheDao = db.metadataEnrichmentCacheDao()
        val tracks = MusicGraph.tracks
        var lastId = 0L
        var batches = 0
        var moreWork = false

        while (currentCoroutineContext().isActive) {
            if (!prefs.deepseekEnabled.value) {
                return Result.success()
            }
            if (!MusicGraph.deepseekKeys.hasKey()) {
                prefs.setDeepseekLastError("DeepSeek API key is not saved")
                return Result.success()
            }
            val batch = trackDao.getTracksNeedingEnrichmentAfter(
                lastId,
                DeepSeekInputMapper.BATCH_SIZE
            )
            if (batch.isEmpty()) {
                break
            }
            lastId = batch.last().id
            batches++
            currentCoroutineContext().ensureActive()

            val genresByTrack = genreDao.getAllGenreNames()
                .groupBy({ it.trackId }, { it.name })
            val skipIds = ArrayList<Long>()
            val cachedUpdates = ArrayList<TrackEnrichment>()
            val candidates = ArrayList<EnrichmentBatchCandidate>()
            val staleCacheHashes = LinkedHashSet<String>()

            batch.forEach { track ->
                val genres = genresByTrack[track.id].orEmpty()
                if (DeepSeekSkipRules.shouldSkip(track, genres)) {
                    skipIds += track.id
                    return@forEach
                }
                val input = DeepSeekInputMapper.create(track, genres)
                val hash = EnrichmentCacheKey.compute(input)
                val cached = cacheDao.get(hash)
                if (cached != null) {
                    val validated = validateCached(cached.responseJson, track.id.toString())
                    if (validated != null) {
                        cachedUpdates += validated.toTrackEnrichment(track.id)
                        return@forEach
                    }
                    staleCacheHashes += hash
                }
                candidates += EnrichmentBatchCandidate(track.id, hash, input)
            }
            val plan = EnrichmentBatchPlanner.plan(candidates)
            val apiInputs = plan.apiInputs

            if (skipIds.isNotEmpty() || staleCacheHashes.isNotEmpty()) {
                db.withTransaction {
                    skipIds.forEach { trackDao.markEnrichmentDone(it) }
                    staleCacheHashes.forEach { cacheDao.delete(it) }
                }
            }
            if (cachedUpdates.isNotEmpty()) {
                tracks.applyDeepSeekEnrichments(cachedUpdates)
            }
            if (apiInputs.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                if (!prefs.deepseekEnabled.value) {
                    return Result.success()
                }
                val capNow = prefs.deepseekMonthlyTokenCap.value
                if (capNow <= 0L || prefs.deepseekTokensUsedThisMonth() >= capNow) {
                    prefs.setDeepseekLastError("Monthly DeepSeek token cap reached")
                    return Result.success()
                }
                val apiKey = MusicGraph.deepseekKeys.read()
                if (apiKey.isNullOrBlank()) {
                    prefs.setDeepseekLastError("DeepSeek API key is not saved")
                    return Result.success()
                }
                val model = prefs.deepseekModel.value
                val rawBatch = DeepSeekClient(apiKey, model).enrich(apiInputs)
                prefs.addDeepseekTokens(rawBatch.totalTokens)
                val now = System.currentTimeMillis()
                val modelUsed = rawBatch.modelUsed ?: model
                db.withTransaction {
                    rawBatch.results.forEach { raw ->
                        val hash = plan.hashesByInputId[raw.id] ?: return@forEach
                        cacheDao.put(
                            MetadataEnrichmentCacheEntity(
                                inputHash = hash,
                                responseJson = raw.json,
                                modelUsed = modelUsed,
                                createdAt = now
                            )
                        )
                    }
                }
                val apiUpdates = rawBatch.results.flatMap { raw ->
                    val hash = plan.hashesByInputId[raw.id] ?: return@flatMap emptyList()
                    val validated = validateCached(raw.json, raw.id) ?: return@flatMap emptyList()
                    plan.trackIdsByHash[hash].orEmpty().map { trackId ->
                        validated.toTrackEnrichment(trackId)
                    }
                }
                if (apiUpdates.isNotEmpty()) {
                    tracks.applyDeepSeekEnrichments(apiUpdates)
                }
                prefs.setDeepseekLastError(null)
            }

            if (batches >= MAX_BATCHES_PER_RUN) {
                if (trackDao.getTracksNeedingEnrichmentAfter(lastId, 1).isNotEmpty()) {
                    moreWork = true
                }
                break
            }
        }

        if (!moreWork && trackDao.getTracksNeedingEnrichmentAfter(0, 1).isEmpty()) {
            prefs.setDeepseekLastError(null)
        }
        return if (moreWork) Result.retry() else Result.success()
    }

    private fun validateCached(
        rawJson: String,
        expectedId: String
    ): DeepSeekEnrichmentResult? =
        runCatching {
            val result = DeepSeekResultValidator.validate(rawJson, expectedId)
            if (result.id == expectedId) result else null
        }.getOrNull()

    private fun DeepSeekEnrichmentResult.toTrackEnrichment(trackId: Long): TrackEnrichment =
        TrackEnrichment(
            trackId = trackId,
            cleanTitle = title,
            primaryArtist = primaryArtist,
            featuredArtists = featuredArtists,
            album = album,
            year = year,
            genres = genres,
            versionTags = versionTags,
            uploaderOrLabel = uploaderOrLabel,
            confidence = confidence,
            needsReview = needsReview
        )

    companion object {
        const val UNIQUE_NAME = "pipemusic-deepseek-enrich"
        const val PERIODIC_NAME = "pipemusic-deepseek-periodic"
        const val INTERVAL_HOURS = 12L
        const val MAX_BATCHES_PER_RUN = 8
        private const val TAG = "MusicEnrich"
        private const val BACKOFF_SECONDS = 30L
        private val RUN_MUTEX = Mutex()

        /**
         * Schedules the periodic Wi-Fi/charging-preferred pass and, when enabled with a saved key,
         * a one-time pass now. WorkManager persists both across process restarts.
         */
        fun scheduleIfEnabled(context: Context) {
            MusicGraph.init(context)
            val prefs = MusicGraph.preferences
            if (!prefs.deepseekEnabled.value || !MusicGraph.deepseekKeys.hasKey()) {
                cancel(context)
                return
            }
            val periodic = PeriodicWorkRequestBuilder<DeepSeekTagWorker>(
                INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresCharging(true)
                        .build()
                )
                .build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    PERIODIC_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    periodic
                )
            }
            enqueueNow(context)
        }

        /** Enqueues a one-time pass requiring Wi-Fi, without requiring the charger. */
        fun enqueueNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<DeepSeekTagWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_SECONDS,
                    TimeUnit.SECONDS
                )
                .build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    UNIQUE_NAME,
                    ExistingWorkPolicy.KEEP,
                    request
                )
            }
        }

        /** Stops scheduled work without clearing pending flags; re-enabling resumes later. */
        fun cancel(context: Context) {
            runCatching {
                val manager = WorkManager.getInstance(context)
                manager.cancelUniqueWork(UNIQUE_NAME)
                manager.cancelUniqueWork(PERIODIC_NAME)
            }
        }
    }
}
