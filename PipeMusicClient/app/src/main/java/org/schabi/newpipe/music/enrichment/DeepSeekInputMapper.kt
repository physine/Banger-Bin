package org.schabi.newpipe.music.enrichment

import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.MetadataNormalizer
import java.util.Locale

/** Maps Room tracks to the text-only input JSON expected by DeepSeek. */
object DeepSeekInputMapper {

    val BATCH_SIZE = 30
    const val MAX_BATCH_SIZE = 40

    fun create(track: TrackEntity, genres: List<String>): DeepSeekTrackInput {
        val originalRawTitle = track.rawTitle.ifBlank { track.title }
        val isLocal = track.type == TRACK_TYPE_LOCAL
        val uploader = track.uploaderOrLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (isLocal) "" else track.artist.trim()
        return DeepSeekTrackInput(
            id = track.id.toString(),
            rawTitle = DeepSeekPreFilter.stripNoise(originalRawTitle),
            uploader = uploader,
            durationSec = (track.durationMs / 1000).coerceAtLeast(0),
            source = sourceOf(track),
            descriptionSnippet = "",
            embeddedTags = DeepSeekEmbeddedTags(
                title = if (isLocal) originalRawTitle.takeIf { it.isNotBlank() } else null,
                artist = if (isLocal) {
                    track.artist.takeIf { it.isNotBlank() }
                } else {
                    track.primaryArtistName?.takeIf { it.isNotBlank() }
                },
                album = if (isLocal) track.album.takeIf { it.isNotBlank() } else null,
                genre = genres.takeIf { it.isNotEmpty() }?.joinToString(", "),
                year = track.year
            )
        )
    }

    /**
     * Maps the legacy NewPipe service id to the source vocabulary from the enrichment spec.
     * Services outside the five listed values keep their own stable upper-case name.
     */
    fun sourceOf(track: TrackEntity): String {
        if (track.type == TRACK_TYPE_LOCAL) {
            return "LOCAL"
        }
        return when (track.serviceId) {
            0 -> "YOUTUBE"
            1 -> "SOUNDCLOUD"
            2 -> "MEDIA_CCC"
            3 -> "PEERTUBE"
            4 -> "BANDCAMP"
            5 -> "BILIBILI"
            6 -> "NICONICO"
            else -> "OTHER"
        }
    }
}

/** Pre-call skip rules. Purely based on stored metadata and the track's current genre names. */
object DeepSeekSkipRules {

    fun shouldSkip(track: TrackEntity, genres: List<String>): Boolean {
        if (track.cleanTitle.isNullOrBlank() || track.primaryArtistName.isNullOrBlank()) {
            return false
        }
        if (genres.none { DeepSeekTaxonomy.isCanonicalGenre(it) }) {
            return false
        }
        val rawTitle = track.rawTitle.ifBlank { track.title }
        return !DeepSeekPreFilter.hasNoise(rawTitle)
    }
}

/**
 * Stable SHA-256 cache key over the API input. Two tracks with the same title, uploader, duration,
 * source and embedded tags share one paid result.
 */
object EnrichmentCacheKey {

    fun compute(input: DeepSeekTrackInput): String {
        val tags = input.embeddedTags
        val tagsPart = listOf(
            tags.title.orEmpty(),
            tags.artist.orEmpty(),
            tags.album.orEmpty(),
            tags.genre.orEmpty(),
            tags.year?.toString().orEmpty()
        ).joinToString(TAG_SEPARATOR) { MetadataNormalizer.normalizeName(it) }
        val payload = listOf(
            MetadataNormalizer.normalizeName(input.rawTitle),
            MetadataNormalizer.normalizeName(input.uploader),
            input.durationSec.toString(),
            input.source.uppercase(Locale.ROOT),
            sha256(tagsPart)
        ).joinToString(FIELD_SEPARATOR)
        return sha256(payload)
    }

    private fun sha256(value: String): String = MessageDigestHolder.sha256(value)

    private const val TAG_SEPARATOR = "\u001f"
    private const val FIELD_SEPARATOR = "\u001e"
}

private object MessageDigestHolder {
    fun sha256(value: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            digest.forEach { byte ->
                append((byte.toInt() and 0xFF).toString(16).padStart(2, '0'))
            }
        }
    }
}
