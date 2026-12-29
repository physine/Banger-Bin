package org.schabi.newpipe.music.enrichment

import java.util.Locale

/**
 * Canonical genre and version-tag vocabulary used to validate DeepSeek output. DeepSeek is never
 * allowed to create micro-genres or version descriptors outside these lists.
 */
object DeepSeekTaxonomy {

    const val UNCLASSIFIED = "Unclassified"
    const val MAX_GENRES = 3

    val GENRE_WHITELIST: List<String> = listOf(
        "Pop",
        "Rock",
        "Indie",
        "Alternative",
        "Hip-Hop",
        "UK Rap",
        "Drill",
        "Trap",
        "R&B",
        "Soul",
        "Electronic",
        "House",
        "Techno",
        "Drum & Bass",
        "Dubstep",
        "Lo-Fi",
        "Ambient",
        "Jazz",
        "Classical",
        "Metal",
        "Punk",
        "Folk",
        "Acoustic",
        "Country",
        "Reggae",
        "Latin",
        "Afrobeat",
        "Soundtrack",
        "Spoken/Podcast",
        "Unclassified"
    )

    val VERSION_TAG_WHITELIST: List<String> = listOf(
        "Slowed",
        "Reverb",
        "Slowed + Reverb",
        "Remix",
        "Live",
        "Acoustic",
        "Instrumental",
        "Karaoke",
        "Cover",
        "Sped Up",
        "Extended",
        "Radio Edit",
        "Demo",
        "Lo-Fi",
        "Edit"
    )

    private val genreLookup: Map<String, String> = buildMap {
        GENRE_WHITELIST.forEach { put(key(it), it) }
        put(key("rap"), "Hip-Hop")
        put(key("hiphop"), "Hip-Hop")
        put(key("rnb"), "R&B")
        put(key("r n b"), "R&B")
        put(key("rhythm and blues"), "R&B")
        put(key("dnb"), "Drum & Bass")
        put(key("drum bass"), "Drum & Bass")
        put(key("lofi"), "Lo-Fi")
        put(key("afrobeats"), "Afrobeat")
        put(key("edm"), "Electronic")
        put(key("electronica"), "Electronic")
        put(key("spoken word"), "Spoken/Podcast")
        put(key("podcast"), "Spoken/Podcast")
        put(key("ost"), "Soundtrack")
        put(key("unknown"), "Unclassified")
        put(key("other"), "Unclassified")
        put(key("ukrap"), "UK Rap")
    }

    private val versionTagLookup: Map<String, String> = buildMap {
        VERSION_TAG_WHITELIST.forEach { put(key(it), it) }
        put(key("slowed and reverb"), "Slowed + Reverb")
        put(key("slowed reverb"), "Slowed + Reverb")
        put(key("spedup"), "Sped Up")
        put(key("speed up"), "Sped Up")
        put(key("lofi"), "Lo-Fi")
        put(key("radio version"), "Radio Edit")
        put(key("extended mix"), "Extended")
        put(key("extended version"), "Extended")
        put(key("live version"), "Live")
        put(key("acoustic version"), "Acoustic")
        put(key("instrumental version"), "Instrumental")
        put(key("cover version"), "Cover")
        put(key("remix version"), "Remix")
        put(key("demo version"), "Demo")
    }

    private val canonicalGenreSet: Set<String> = GENRE_WHITELIST.toSet()

    /** Case/punctuation-insensitive key; `&` and `and` are treated as the same word. */
    private fun key(value: String): String = value.lowercase(Locale.ROOT)
        .replace("&", " and ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun canonicalGenre(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) {
            return null
        }
        return genreLookup[key(value)]
    }

    fun canonicalVersionTag(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) {
            return null
        }
        return versionTagLookup[key(value)]
    }

    fun isCanonicalGenre(raw: String?): Boolean {
        val canonical = canonicalGenre(raw) ?: return false
        return canonical in canonicalGenreSet
    }

    data class VersionTagNormalization(
        val tags: List<String>,
        val hadInvalidTags: Boolean
    )

    fun normalizeVersionTags(raw: Iterable<String>): VersionTagNormalization {
        val result = LinkedHashSet<String>()
        var invalid = false
        raw.forEach { value ->
            val canonical = canonicalVersionTag(value)
            if (canonical == null) {
                if (value.isNotBlank()) {
                    invalid = true
                }
            } else {
                result.add(canonical)
            }
        }
        return VersionTagNormalization(result.toList(), invalid)
    }

    data class GenreNormalization(
        /** Canonical validated genres; [UNCLASSIFIED] when no valid genre survived. */
        val genres: List<String>,
        /** True when no valid genre survived validation (including an empty model answer). */
        val isEmpty: Boolean,
        /** True when at least one model genre was outside the whitelist. */
        val hadInvalidGenre: Boolean,
        /** True when more than [MAX_GENRES] valid genres were supplied and truncated. */
        val hadOverflow: Boolean,
        /** True when a genre term was also present in the version-tag list and removed. */
        val hadVersionOverlap: Boolean
    )

    /**
     * Validates and deduplicates model genres. Version tags are never allowed to leak into
     * genres; if nothing valid remains the result is [UNCLASSIFIED] and [GenreNormalization.isEmpty]
     * tells the caller to flag the track for review.
     */
    fun normalizeGenres(raw: Iterable<String>, versionTags: List<String>): GenreNormalization {
        val versionSet = versionTags.map { it.lowercase(Locale.ROOT) }.toSet()
        val accepted = LinkedHashSet<String>()
        var invalid = false
        var overlap = false
        raw.forEach { value ->
            if (value.isBlank()) {
                return@forEach
            }
            val canonical = canonicalGenre(value)
            if (canonical == null) {
                invalid = true
                return@forEach
            }
            if (canonical.lowercase(Locale.ROOT) in versionSet) {
                overlap = true
                return@forEach
            }
            accepted.add(canonical)
        }
        val empty = accepted.isEmpty()
        val overflow = accepted.size > MAX_GENRES
        val limited = accepted.take(MAX_GENRES)
        return GenreNormalization(
            genres = if (empty) listOf(UNCLASSIFIED) else limited,
            isEmpty = empty,
            hadInvalidGenre = invalid,
            hadOverflow = overflow,
            hadVersionOverlap = overlap
        )
    }
}
