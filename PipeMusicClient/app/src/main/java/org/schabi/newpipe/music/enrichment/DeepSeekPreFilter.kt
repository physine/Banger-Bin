package org.schabi.newpipe.music.enrichment

/**
 * Cheap local cleaning applied before text reaches DeepSeek. It removes only the obvious uploader
 * clutter listed in the enrichment spec; the original title stays untouched in the track row.
 */
object DeepSeekPreFilter {

    private val noisePatterns: List<Regex> = listOf(
        Regex("(?i)vevo\\b"),
        Regex("(?i)\\s*-\\s*topic\\b"),
        Regex("(?i)[\\[(]\\s*(official video|official audio|lyrics|hd|remastered)\\s*[\\])]")
    )

    /** Used for the skip check: noise words count even when they are not wrapped in brackets. */
    private val noiseWordPattern = Regex(
        "(?i)\\b(official video|official audio|lyrics|hd|remastered)\\b"
    )

    /** True when the raw title still carries one of the obvious noise markers. */
    fun hasNoise(rawTitle: String): Boolean =
        noiseWordPattern.containsMatchIn(rawTitle) ||
            noisePatterns.any { pattern -> pattern.containsMatchIn(rawTitle) }

    /**
     * Strips known noise and redundant whitespace. Falls back to the trimmed original when the
     * title consists only of noise, so an empty title is never sent to the API.
     */
    fun stripNoise(rawTitle: String): String {
        var cleaned = rawTitle
        noisePatterns.forEach { pattern ->
            cleaned = pattern.replace(cleaned, " ")
        }
        cleaned = cleaned.replace(Regex("\\s+"), " ").trim()
        cleaned = cleaned.trim('-', '–', '—', '|', ':', ';').trim()
        return cleaned.ifBlank { rawTitle.trim() }
    }
}
