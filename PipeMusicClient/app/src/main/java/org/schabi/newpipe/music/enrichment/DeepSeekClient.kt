package org.schabi.newpipe.music.enrichment

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Text-only DeepSeek chat-completions client. It sends metadata JSON and never audio or file
 * paths. 429/5xx responses and network errors are retried with exponential backoff; the worker
 * handles final failure off WorkManager's own retry policy.
 */
class DeepSeekClient(
    private val apiKey: String,
    private val model: String,
    private val endpoint: String = ENDPOINT,
    private val http: OkHttpClient = defaultHttpClient,
    private val maxRetries: Int = 3,
    private val retryDelay: suspend (Long) -> Unit = { delay(it) }
) {
    init {
        require(apiKey.isNotBlank()) { "DeepSeek API key is missing" }
        require(model.isNotBlank()) { "DeepSeek model is missing" }
    }

    suspend fun enrich(inputs: List<DeepSeekTrackInput>): DeepSeekRawBatch {
        require(inputs.isNotEmpty()) { "Cannot enrich an empty batch" }
        require(inputs.size <= DeepSeekInputMapper.MAX_BATCH_SIZE) {
            "DeepSeek batch is larger than ${DeepSeekInputMapper.MAX_BATCH_SIZE}"
        }
        val requestBody = requestBody(inputs)
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", JSON_MEDIA_TYPE.toString())
                .post(requestBody)
                .build()
            val response = try {
                execute(request)
            } catch (e: IOException) {
                if (attempt >= maxRetries) {
                    throw DeepSeekRetryableException("DeepSeek network error", e)
                }
                retryDelay(backoffMillis(attempt))
                attempt++
                continue
            }

            val retryAfterHeader = response.header("Retry-After")
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                if (code == 429 || code >= 500) {
                    if (attempt >= maxRetries) {
                        throw DeepSeekRetryableException(
                            if (code == 429) {
                                "DeepSeek rate limit exceeded (HTTP 429)"
                            } else {
                                "DeepSeek server error (HTTP $code)"
                            }
                        )
                    }
                    retryDelay(retryAfterMillis(retryAfterHeader) ?: backoffMillis(attempt))
                    attempt++
                    continue
                }
                throw DeepSeekPermanentException(code, "DeepSeek request failed (HTTP $code)")
            }

            val body = try {
                response.use { it.body?.string() ?: throw IOException("empty response body") }
            } catch (e: IOException) {
                if (attempt >= maxRetries) {
                    throw DeepSeekRetryableException("DeepSeek network error", e)
                }
                retryDelay(backoffMillis(attempt))
                attempt++
                continue
            }
            return DeepSeekResponseParser.parseApiResponse(body, inputs)
        }
    }

    private fun requestBody(inputs: List<DeepSeekTrackInput>): okhttp3.RequestBody {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", DeepSeekPrompt.SYSTEM_PROMPT))
            .put(
                JSONObject()
                    .put("role", "user")
                    .put("content", DeepSeekPrompt.buildUserPrompt(inputs))
            )
        val payload = JSONObject()
            .put("model", model)
            .put("temperature", 0.1)
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("messages", messages)
            .toString()
        return payload.toRequestBody(JSON_MEDIA_TYPE)
    }

    /** Enqueues the call so coroutine cancellation can cancel the in-flight HTTP request. */
    private suspend fun execute(request: Request): Response = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWith(Result.failure(e))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resumeWith(Result.success(response))
                } else {
                    response.close()
                }
            }
        })
    }

    companion object {
        const val ENDPOINT = "https://api.deepseek.com/chat/completions"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val defaultHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(150, TimeUnit.SECONDS)
                .build()
        }

        internal fun backoffMillis(attempt: Int): Long =
            (1_000L shl attempt.coerceIn(0, 10)).coerceAtMost(30_000L)

        internal fun retryAfterMillis(header: String?): Long? {
            val seconds = header?.trim()?.toLongOrNull() ?: return null
            if (seconds <= 0L) {
                return null
            }
            return (seconds * 1_000L).coerceAtMost(60_000L)
        }
    }
}
