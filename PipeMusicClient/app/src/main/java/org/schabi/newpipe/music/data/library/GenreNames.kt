package org.schabi.newpipe.music.data.library

/**
 * Cleans genre strings from file tags, service tags and the manual genre editor. Multiple genres
 * may be separated by commas, semicolons, pipes or newlines. Slashes are kept because values such
 * as "Hip-Hop/Rap" are commonly a single genre tag.
 */
object GenreNames {

    private val separators = Regex("[;,\\n|]+")
    private val whitespace = Regex("\\s+")
    private const val MAX_GENRES = 8
    private const val MAX_LENGTH = 60

    fun parse(raw: String?): List<String> =
        if (raw.isNullOrBlank()) emptyList() else clean(listOf(raw))

    fun clean(names: Iterable<String>): List<String> {
        val unique = LinkedHashMap<String, String>()
        names.forEach { raw ->
            raw.split(separators).forEach { part ->
                val cleaned = part.trim()
                    .replace(whitespace, " ")
                    .take(MAX_LENGTH)
                    .trim()
                if (cleaned.isEmpty()) {
                    return@forEach
                }
                val key = MetadataNormalizer.normalizeName(cleaned)
                if (key.isNotEmpty()) {
                    unique.putIfAbsent(key, cleaned)
                }
            }
        }
        return unique.values.take(MAX_GENRES)
    }
}
