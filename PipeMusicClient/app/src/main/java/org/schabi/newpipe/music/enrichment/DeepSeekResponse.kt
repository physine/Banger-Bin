package org.schabi.newpipe.music.enrichment

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ceil

/** Base type for DeepSeek enrichment failures. Messages never contain the API key. */
open class DeepSeekException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Network/rate-limit/server failures that callers should retry later. */
class DeepSeekRetryableException(message: String, cause: Throwable? = null) :
    DeepSeekException(message, cause)

/** Permanent API errors such as an invalid key or a malformed request. */
class DeepSeekPermanentException(val statusCode: Int, message: String) :
    DeepSeekException(message)

/** The response did not contain the JSON object the prompt asked for. */
class DeepSeekProtocolException(message: String) : DeepSeekException(message)

object DeepSeekResponseParser {

    /**
     * Parses a chat-completions response and returns the raw result objects that match the track
     * ids in [requested]. Extra or hallucinated ids are ignored.
     */
    fun parseApiResponse(body: String, requested: List<DeepSeekTrackInput>): DeepSeekRawBatch {
        val root = try {
            JSONObject(body)
        } catch (e: JSONException) {
            throw DeepSeekProtocolException("DeepSeek response was not a JSON object")
        }
        val choices = root.optJSONArray("choices")
            ?: throw DeepSeekProtocolException("DeepSeek response has no choices")
        val message = choices.optJSONObject(0)?.optJSONObject("message")
            ?: throw DeepSeekProtocolException("DeepSeek response has no message")
        val content = message.optString("content", "")
        if (content.isBlank()) {
            throw DeepSeekProtocolException("DeepSeek response content is empty")
        }
        val parsed = try {
            JSONObject(extractJsonText(content))
        } catch (e: JSONException) {
            throw DeepSeekProtocolException("DeepSeek content was not valid JSON")
        }
        val resultsJson = parsed.optJSONArray("results")
            ?: throw DeepSeekProtocolException("DeepSeek content has no results array")
        val requestedIds = requested.map { it.id }.toSet()
        val byId = LinkedHashMap<String, String>()
        for (index in 0 until resultsJson.length()) {
            val item = resultsJson.optJSONObject(index) ?: continue
            val id = item.optString("id", "").trim()
            if (id.isNotEmpty() && id in requestedIds) {
                byId[id] = item.toString()
            }
        }
        if (byId.isEmpty()) {
            throw DeepSeekProtocolException("DeepSeek returned no matching track results")
        }
        val usage = root.optJSONObject("usage")
        val reportedTokens = usage?.optLong("total_tokens", 0L)?.takeIf { it > 0L }
        val totalTokens = reportedTokens
            ?: DeepSeekTokenEstimator.estimate(requested, content.length)
        return DeepSeekRawBatch(
            results = byId.map { (id, json) -> DeepSeekRawResult(id, json) },
            totalTokens = totalTokens,
            modelUsed = root.optString("model", "").trim().takeIf { it.isNotEmpty() }
        )
    }

    private fun extractJsonText(content: String): String {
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
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1)
        }
        throw DeepSeekProtocolException("DeepSeek content was not a JSON object")
    }
}

/** Rough local token estimate used only when the API omits its usage block. */
object DeepSeekTokenEstimator {
    fun estimate(inputs: List<DeepSeekTrackInput>, outputChars: Int): Long {
        val inputChars = inputs.sumOf { it.toJson().toString().length } +
            DeepSeekPrompt.SYSTEM_PROMPT.length + 500
        val total = ceil(inputChars / 4.0).toLong() + ceil(outputChars / 4.0).toLong()
        return total.coerceAtLeast(1L)
    }
}

/** Validates, canonicalises and post-processes one raw DeepSeek result object. */
object DeepSeekResultValidator {

    fun validate(rawJson: String, expectedId: String? = null): DeepSeekEnrichmentResult {
        val raw = try {
            JSONObject(rawJson)
        } catch (e: JSONException) {
            throw DeepSeekProtocolException("DeepSeek result was not a JSON object")
        }
        return validate(raw, expectedId)
    }

    fun validate(raw: JSONObject, expectedId: String? = null): DeepSeekEnrichmentResult {
        val id = raw.optString("id", "").trim().ifEmpty { expectedId.orEmpty() }
        if (id.isEmpty()) {
            throw DeepSeekProtocolException("DeepSeek result is missing the track id")
        }

        var needsReview = false
        val title = cleanText(stringOrNull(raw, "title")).also {
            if (it.isEmpty()) {
                needsReview = true
            }
        }
        val primaryArtist = cleanText(stringOrNull(raw, "primaryArtist")).also {
            if (it.isEmpty()) {
                needsReview = true
            }
        }
        val featured = normalizeNames(stringList(raw, "featuredArtists"), primaryArtist)
        val album = cleanText(stringOrNull(raw, "album")).takeIf { it.isNotEmpty() }
        val year = parseYear(raw) { needsReview = true }
        val uploaderOrLabel = cleanText(stringOrNull(raw, "uploaderOrLabel"))
            .takeIf { it.isNotEmpty() }

        var rawConfidence = Double.NaN
        if (raw.has("confidence") && !raw.isNull("confidence")) {
            rawConfidence = raw.optDouble("confidence", Double.NaN)
        }
        val confidence: Float = when {
            !rawConfidence.isFinite() -> {
                needsReview = true
                0f
            }
            rawConfidence < 0.0 || rawConfidence > 1.0 -> {
                needsReview = true
                rawConfidence.coerceIn(0.0, 1.0).toFloat()
            }
            else -> rawConfidence.toFloat()
        }
        if (confidence < 0.6f) {
            needsReview = true
        }

        val versionRaw = stringList(raw, "versionTags")
        val versionNormalization = DeepSeekTaxonomy.normalizeVersionTags(versionRaw)
        if (versionNormalization.hadInvalidTags) {
            needsReview = true
        }
        val genresNormalization = DeepSeekTaxonomy.normalizeGenres(
            stringList(raw, "genres"),
            versionNormalization.tags
        )
        if (genresNormalization.isEmpty ||
            genresNormalization.hadInvalidGenre ||
            genresNormalization.hadOverflow
        ) {
            needsReview = true
        }

        return DeepSeekEnrichmentResult(
            id = id,
            title = title,
            primaryArtist = primaryArtist,
            featuredArtists = featured,
            album = album,
            year = year,
            genres = genresNormalization.genres,
            versionTags = versionNormalization.tags,
            uploaderOrLabel = uploaderOrLabel,
            confidence = confidence,
            needsReview = needsReview
        )
    }

    private fun stringOrNull(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) {
            return null
        }
        return obj.optString(key, "")
    }

    private fun stringList(obj: JSONObject, key: String): List<String> {
        val array = obj.optJSONArray(key) ?: return emptyList()
        return rawList(array).mapNotNull { value ->
            val text = (value as? String)?.trim().takeIf { !it.isNullOrEmpty() }
            text
        }
    }

    private fun rawList(array: JSONArray): List<Any?> =
        (0 until array.length()).map { array.opt(it) }

    private fun cleanText(value: String?): String =
        value.orEmpty().replace(Regex("\\s+"), " ").trim()

    private fun normalizeNames(values: List<String>, primary: String): List<String> {
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        values.forEach { raw ->
            val name = cleanText(raw)
            if (name.isEmpty()) {
                return@forEach
            }
            val key = name.lowercase(Locale.ROOT)
            if (key == primary.lowercase(Locale.ROOT) || !seen.add(key)) {
                return@forEach
            }
            result.add(name)
        }
        return result
    }

    private fun parseYear(raw: JSONObject, onInvalid: () -> Unit): Int? {
        if (!raw.has("year") || raw.isNull("year")) {
            return null
        }
        val value = raw.optInt("year", Int.MIN_VALUE)
        if (value in 1000..2100) {
            return value
        }
        onInvalid()
        return null
    }
}
