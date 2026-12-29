package org.schabi.newpipe.music.enrichment

import org.json.JSONObject

/** Optional tags that are already attached to a track; sent only as text hints. */
data class DeepSeekEmbeddedTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val year: Int? = null
)

/** One track's text-only payload for a DeepSeek enrichment request. */
data class DeepSeekTrackInput(
    val id: String,
    val rawTitle: String,
    val uploader: String,
    val durationSec: Long,
    val source: String,
    val descriptionSnippet: String,
    val embeddedTags: DeepSeekEmbeddedTags
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("rawTitle", rawTitle)
        put("uploader", uploader)
        put("durationSec", durationSec)
        put("source", source)
        put("descriptionSnippet", descriptionSnippet)
        put(
            "embeddedTags",
            JSONObject().apply {
                put("title", embeddedTags.title ?: JSONObject.NULL)
                put("artist", embeddedTags.artist ?: JSONObject.NULL)
                put("album", embeddedTags.album ?: JSONObject.NULL)
                put("genre", embeddedTags.genre ?: JSONObject.NULL)
                put("year", embeddedTags.year ?: JSONObject.NULL)
            }
        )
    }
}

/** Validated and canonicalised result for one track. */
data class DeepSeekEnrichmentResult(
    val id: String,
    val title: String,
    val primaryArtist: String,
    val featuredArtists: List<String>,
    val album: String?,
    val year: Int?,
    val genres: List<String>,
    val versionTags: List<String>,
    val uploaderOrLabel: String?,
    val confidence: Float,
    val needsReview: Boolean
)

/** Raw result item as returned by the model, ready to be cached. */
data class DeepSeekRawResult(
    val id: String,
    val json: String
)

/** One parsed API response: per-track raw JSON plus the token usage reported by DeepSeek. */
data class DeepSeekRawBatch(
    val results: List<DeepSeekRawResult>,
    val totalTokens: Long,
    val modelUsed: String?
)
