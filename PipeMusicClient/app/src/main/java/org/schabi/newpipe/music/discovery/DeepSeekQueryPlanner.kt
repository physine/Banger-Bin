package org.schabi.newpipe.music.discovery

import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.music.data.MusicPreferences
import org.schabi.newpipe.music.enrichment.DeepSeekClient
import org.schabi.newpipe.music.enrichment.DeepSeekKeyStore
import org.schabi.newpipe.music.enrichment.DeepSeekTaxonomy
import org.schabi.newpipe.music.enrichment.executeDeepSeekRequest
import java.security.MessageDigest

data class DiscoveryQueryPlan(
    val queries: List<String>,
    val genres: List<String>,
    val era: String?,
    val excludeVersionTags: List<String>
)

/**
 * Turns a short natural-language/mood prompt into search queries using DeepSeek. Only text is sent;
 * the model never receives audio and returns no track ids or URLs. Plans are cached by input hash.
 */
class DeepSeekQueryPlanner(
    private val keyStore: DeepSeekKeyStore,
    private val preferences: MusicPreferences,
    private val store: DiscoveryStore
) : DiscoveryProvider {

    override suspend fun fetchCandidates(seed: DiscoverySeed): List<TrackCandidate> =
        fetchCandidates(seed, forceRefresh = false)

    suspend fun fetchCandidates(
        seed: DiscoverySeed,
        forceRefresh: Boolean
    ): List<TrackCandidate> {
        val prompt = seed.moodPrompt?.trim()?.takeIf { it.isNotEmpty() } ?: defaultPrompt(seed)
        val plan = plan(prompt, seed, forceRefresh) ?: return emptyList()
        return plan.queries.map { query ->
            TrackCandidate(
                title = query,
                artist = "",
                durationHintSec = null,
                source = DiscoverySource.DEEPSEEK,
                queryOrUrl = query,
                artworkUrl = null,
                reasonLabel = "Planned by DeepSeek",
                confidence = 0.66f,
                type = DiscoveryEntryType.FRESH,
                queryOnly = true,
                excludeVersionTags = plan.excludeVersionTags
            )
        }
    }

    suspend fun plan(
        prompt: String,
        seed: DiscoverySeed = DiscoverySeed(),
        forceRefresh: Boolean = false
    ): DiscoveryQueryPlan? {
        val apiKey = keyStore.read()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cap = preferences.deepseekMonthlyTokenCap.value
        if (cap <= 0L || preferences.deepseekTokensUsedThisMonth() >= cap) {
            return null
        }
        val model = preferences.deepseekModel.value.trim().ifEmpty { "deepseek-chat" }
        val normalizedPrompt = prompt.trim().replace(Regex("\\s+"), " ")
        if (normalizedPrompt.isEmpty()) {
            return null
        }
        val input = listOf(
            normalizedPrompt,
            seed.artist.orEmpty().trim(),
            seed.title.orEmpty().trim(),
            seed.genres.take(4).joinToString(","),
            model
        ).joinToString("\n")
        val inputHash = sha256(input)
        val cacheKey = "discovery-plan:$inputHash"
        if (!forceRefresh) {
            store.getCached(cacheKey)?.let { cached ->
                parsePlanJson(cached)?.let { return it }
            }
        }

        val system = buildString {
            appendLine(
                "You are a music discovery query planner. Return ONLY a valid JSON object, " +
                    "no prose and no markdown, matching this schema:"
            )
            appendLine(
                """{"queries":["short search query"],"genres":["Hip-Hop"],"era":"1990s|null","excludeVersionTags":["Slowed"]}"""
            )
            appendLine("Rules:")
            appendLine("- Return 1 to 4 short search-engine queries.")
            appendLine("- Never include URLs, file paths or invented track ids.")
            appendLine("- genres ONLY from: ${DeepSeekTaxonomy.GENRE_WHITELIST.joinToString(", ")}")
            appendLine(
                "- excludeVersionTags ONLY from: " +
                    DeepSeekTaxonomy.VERSION_TAG_WHITELIST.joinToString(", ")
            )
            append("- era is a short decade/period or null.")
        }
        val user = JSONObject()
            .put("prompt", prompt)
            .put("seed", JSONObject().apply {
                put("artist", seed.artist ?: JSONObject.NULL)
                put("title", seed.title ?: JSONObject.NULL)
                put("genres", JSONArray(seed.genres.take(4)))
            })
            .toString()
        val payload = JSONObject()
            .put("model", model)
            .put("temperature", 0.2)
            .put("response_format", JSONObject().put("type", "json_object"))
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", user))
            )
            .toString()
        val request = Request.Builder()
            .url(DeepSeekClient.ENDPOINT)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", JSON_MEDIA_TYPE.toString())
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val content = try {
            executeDeepSeekRequest(DeepSeekClient.defaultHttpClient, request).use { response ->
                if (!response.isSuccessful) {
                    return null
                }
                val body = response.body?.string() ?: return null
                val payloadJson = JSONObject(body)
                val tokens = payloadJson.optJSONObject("usage")
                    ?.optLong("total_tokens", 0L)
                    ?: 0L
                if (tokens > 0L) {
                    preferences.addDeepseekTokens(tokens)
                }
                payloadJson.optJSONArray("choices")
                    ?.optJSONObject(0)?.optJSONObject("message")
                    ?.optString("content", "")
                    ?: ""
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return null
        }
        if (content.isBlank()) {
            return null
        }
        val planJson = extractJson(content) ?: return null
        val plan = parsePlanJson(planJson) ?: return null
        store.putCached(cacheKey, planJson)
        return plan
    }

    private fun parsePlanJson(raw: String): DiscoveryQueryPlan? = runCatching {
        val json = JSONObject(raw)
        val queries = json.optJSONArray("queries").toStringList()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(4)
        if (queries.isEmpty()) {
            return@runCatching null
        }
        val genres = json.optJSONArray("genres").toStringList()
            .mapNotNull { DeepSeekTaxonomy.canonicalGenre(it) }
            .distinct()
            .take(5)
        val era = json.optString("era", "").trim().takeIf { it.isNotEmpty() && it != "null" }
        val exclude = json.optJSONArray("excludeVersionTags").toStringList()
            .flatMap { DeepSeekTaxonomy.normalizeVersionTags(listOf(it)).tags }
            .distinct()
        DiscoveryQueryPlan(
            queries = queries,
            genres = genres,
            era = era,
            excludeVersionTags = exclude
        )
    }.getOrNull()

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) {
            return emptyList()
        }
        val out = ArrayList<String>()
        for (index in 0 until length()) {
            val value = optString(index, "").trim()
            if (value.isNotEmpty()) {
                out += value
            }
        }
        return out
    }

    private fun extractJson(content: String): String? {
        var text = content.trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```")
            if (text.startsWith("json", ignoreCase = true)) {
                text = text.substring(4)
            }
            if (text.endsWith("```")) {
                text = text.removeSuffix("```")
            }
            text = text.trim()
        }
        if (text.startsWith("{")) {
            return text
        }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        return if (start >= 0 && end > start) text.substring(start, end + 1) else null
    }

    private fun defaultPrompt(seed: DiscoverySeed): String {
        val artist = seed.artist?.takeIf { it.isNotBlank() }
        val title = seed.title?.takeIf { it.isNotBlank() }
        val genres = seed.genres.filter { it.isNotBlank() }.take(3)
        return when {
            artist != null && genres.isNotEmpty() ->
                "Discover new tracks like $artist and ${genres.joinToString(", ")}. Avoid duplicating my library."
            artist != null -> "Discover new tracks like $artist. Avoid duplicating my library."
            title != null -> "Discover new tracks similar to $title. Avoid duplicating my library."
            genres.isNotEmpty() -> "Discover new ${genres.joinToString(", ")} tracks."
            else -> "Discover fresh music for my taste."
        }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
