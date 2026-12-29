package org.schabi.newpipe.music.data.library

import org.json.JSONArray
import java.util.Locale

/** Validated DeepSeek output ready to be applied to one track in Room. */
data class TrackEnrichment(
    val trackId: Long,
    val cleanTitle: String,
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

/** JSON encode/decode helpers for the canonical version-tag array stored on a track. */
object VersionTagJson {

    fun encode(tags: List<String>): String {
        val array = JSONArray()
        tags.forEach { array.put(it) }
        return array.toString()
    }

    fun decode(json: String?): List<String> {
        if (json.isNullOrBlank()) {
            return emptyList()
        }
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                array.optString(index, "").trim().takeIf { it.isNotEmpty() }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun normalizedSet(json: String?): Set<String> =
        decode(json).map { it.lowercase(Locale.ROOT) }.toSet()

    /** True when two version-tag arrays contain the same tags, ignoring order and casing. */
    fun same(left: String?, right: String?): Boolean =
        normalizedSet(left) == normalizedSet(right)
}
