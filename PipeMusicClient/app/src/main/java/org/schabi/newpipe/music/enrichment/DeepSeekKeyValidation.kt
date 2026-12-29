package org.schabi.newpipe.music.enrichment

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One selectable DeepSeek model, with the display name returned by the models endpoint. */
data class DeepSeekModelInfo(
    val id: String,
    val displayName: String?
) {
    /** Human-readable label; includes the API id so the chosen value is unambiguous. */
    val label: String
        get() = if (displayName.isNullOrBlank() || displayName.equals(id, ignoreCase = true)) {
            id
        } else {
            "$displayName ($id)"
        }
}

/** Why a key check could not produce a definitive accepted/rejected result. */
enum class DeepSeekKeyProblem { NETWORK, SERVER, UNEXPECTED }

sealed interface DeepSeekKeyCheckResult {
    /** The key was accepted; [models] is the current account model list (may be empty). */
    data class Valid(val models: List<DeepSeekModelInfo>) : DeepSeekKeyCheckResult

    /** DeepSeek answered 401/403: the saved key is wrong or revoked. */
    data object Invalid : DeepSeekKeyCheckResult

    /** No definitive answer; the key remains saved and can be checked again later. */
    data class Unverified(val problem: DeepSeekKeyProblem) : DeepSeekKeyCheckResult
}

/**
 * Model-list parsing and the built-in fallback choices shown before a key is verified. The current
 * DeepSeek models endpoint returns model ids such as `deepseek-flash` and `deepseek-v4-pro`; legacy
 * ids stay in the fallback so an older saved preference is never lost.
 */
object DeepSeekModelCatalog {

    val FALLBACK: List<DeepSeekModelInfo> = listOf(
        DeepSeekModelInfo("deepseek-flash", "DeepSeek V4.1 Flash"),
        DeepSeekModelInfo("deepseek-v4-pro", "DeepSeek V4 Pro"),
        DeepSeekModelInfo("deepseek-chat", "DeepSeek Chat")
    )

    fun parseModels(body: String): List<DeepSeekModelInfo> {
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
            ?: return emptyList()
        val models = LinkedHashMap<String, DeepSeekModelInfo>()
        for (index in 0 until data.length()) {
            val item = data.optJSONObject(index) ?: continue
            val id = item.optString("id", "").trim()
            if (id.isEmpty()) {
                continue
            }
            val name = item.optString("name", "").trim().takeIf { it.isNotEmpty() }
            models.putIfAbsent(id, DeepSeekModelInfo(id, name))
        }
        return models.values.toList()
    }

    /**
     * Options for the model picker. Verified models win; otherwise the fallback list is shown.
     * The currently selected id is always present so the picker never displays an unlisted value.
     */
    fun merge(current: String, fetched: List<DeepSeekModelInfo>): List<DeepSeekModelInfo> {
        val ordered = LinkedHashMap<String, DeepSeekModelInfo>()
        val currentId = current.trim()
        if (currentId.isNotEmpty()) {
            val selected = fetched.firstOrNull { it.id == currentId }
                ?: FALLBACK.firstOrNull { it.id == currentId }
                ?: DeepSeekModelInfo(currentId, null)
            ordered[selected.id] = selected
        }
        fetched.forEach { ordered.putIfAbsent(it.id, it) }
        FALLBACK.forEach { ordered.putIfAbsent(it.id, it) }
        return ordered.values.toList()
    }
}

/**
 * Verifies the API key with a free GET /models request. This never sends audio text and never
 * consumes model tokens; 401/403 means the key is wrong, while network/5xx results leave the key
 * saved but unverified.
 */
object DeepSeekKeyValidator {

    const val MODELS_ENDPOINT = "https://api.deepseek.com/models"

    private val validationHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    suspend fun verify(
        apiKey: String,
        endpoint: String = MODELS_ENDPOINT,
        http: OkHttpClient = validationHttpClient
    ): DeepSeekKeyCheckResult {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return DeepSeekKeyCheckResult.Invalid
        }
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .get()
            .build()
        val response = try {
            executeDeepSeekRequest(http, request)
        } catch (e: IOException) {
            return DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.NETWORK)
        }
        return response.use { result ->
            if (!result.isSuccessful) {
                return@use when (result.code) {
                    401, 403 -> DeepSeekKeyCheckResult.Invalid
                    429 -> DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.SERVER)
                    in 500..599 -> DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.SERVER)
                    else -> DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.UNEXPECTED)
                }
            }
            val body = try {
                result.body?.string().orEmpty()
            } catch (e: IOException) {
                return@use DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.NETWORK)
            }
            DeepSeekKeyCheckResult.Valid(DeepSeekModelCatalog.parseModels(body))
        }
    }
}
