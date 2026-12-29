package org.schabi.newpipe.music.data.library

import java.util.Locale

/**
 * Small, pure metadata normalisation helpers. Names are deliberately kept close to SQL's
 * `LOWER(TRIM(...))` so the v3→v4 migration backfill and runtime lookups resolve to the same
 * Artist/Genre rows.
 */
object MetadataNormalizer {

    private val whitespace = Regex("\\s+")
    private val bracketGroup = Regex("[\\(\\[\\{]([^\\)\\]\\}]*)[\\)\\]\\}]")
    private val titleDecorations = listOf(
        "official video",
        "official audio",
        "official music video",
        "lyrics",
        "lyric video",
        "remastered",
        "remaster",
        "visualizer",
        "audio"
    )

    /** Canonical key for artist/genre names; matches the migration's LOWER(TRIM(...)) key. */
    fun normalizeName(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(whitespace, " ")

    /**
     * Candidate key for duplicate pre-filtering: lowercase, punctuation collapsed and common
     * title decorations such as "(Official Video)" or "[Lyrics]" removed.
     */
    fun normalizeTitle(value: String): String {
        val stripped = bracketGroup.replace(value) { match ->
            val inner = match.groupValues[1]
            if (titleDecorations.any { inner.contains(it, ignoreCase = true) }) "" else match.value
        }
        val cleaned = stripped
            .lowercase(Locale.ROOT)
            .replace("'", "")
            .replace("’", "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .replace(whitespace, " ")
            .trim()
        return cleaned.ifEmpty { normalizeName(value) }
    }
}
