package org.schabi.newpipe.music.commands

import org.schabi.newpipe.music.data.library.MetadataNormalizer
import java.util.Locale

/**
 * Heuristics for turning an artist search into a playlist of songs rather than compilations,
 * mixes or full-album uploads. Strict matching requires the channel/uploader to look like the
 * artist (with common auto-generated channel suffixes); fallback matching may use the title only
 * when no strict results exist for an obscure artist.
 */
object CommandArtistMatcher {

    private const val MAX_TRACK_SECONDS = 20L * 60L

    private val ignoredTokens = setOf(
        "the", "a", "an", "and", "feat", "ft", "featuring", "with"
    )

    private val uploaderDecorations = setOf(
        "topic", "vevo", "official", "music", "tv", "channel", "audio", "video",
        "lyrics", "lyric", "records", "entertainment", "media", "hd", "remastered",
        "remaster"
    )

    private val compilationPatterns = listOf(
        Regex("\\bplaylist\\b"),
        Regex("\\bnon[\\s-]?stop\\b"),
        Regex("\\bcompilation\\b"),
        Regex("\\bfull\\s+album\\b"),
        Regex("\\bgreatest\\s+hits\\b"),
        Regex("\\ball\\s+songs\\b"),
        Regex("\\btop\\s+\\d+\\b"),
        Regex("\\btop\\s+(?:songs?|tracks?)\\b"),
        Regex("\\bmix\\b"),
        Regex("\\bmost\\s+popular\\b"),
        Regex("\\b1\\s*hour\\b")
    )

    fun uploaderMatchesArtist(artist: String, uploader: String): Boolean {
        val artistTokens = tokens(artist)
        val uploaderTokens = tokens(uploader)
        if (artistTokens.isEmpty() || uploaderTokens.isEmpty()) {
            return false
        }
        if (artistTokens.all { it in uploaderTokens } &&
            (uploaderTokens - artistTokens).all { it in uploaderDecorations }
        ) {
            return true
        }
        val artistCompact = MetadataNormalizer.normalizeTitle(artist).replace(" ", "")
        val uploaderCompact = MetadataNormalizer.normalizeTitle(uploader).replace(" ", "")
        if (artistCompact.isEmpty() || uploaderCompact.isEmpty()) {
            return false
        }
        if (uploaderCompact == artistCompact) {
            return true
        }
        if (uploaderCompact.startsWith(artistCompact)) {
            val rest = uploaderCompact.removePrefix(artistCompact)
            if (rest in uploaderDecorations) {
                return true
            }
        }
        return false
    }

    fun looksLikeCompilation(title: String): Boolean {
        val lower = title.lowercase(Locale.ROOT)
        return compilationPatterns.any { it.containsMatchIn(lower) }
    }

    fun isSongLength(durationSeconds: Long): Boolean =
        durationSeconds <= 0L || durationSeconds <= MAX_TRACK_SECONDS

    fun isArtistSong(
        artist: String,
        title: String,
        uploader: String,
        durationSeconds: Long
    ): Boolean = uploaderMatchesArtist(artist, uploader) &&
        !looksLikeCompilation(title) &&
        isSongLength(durationSeconds)

    fun isLooseArtistSong(
        artist: String,
        title: String,
        uploader: String,
        durationSeconds: Long
    ): Boolean {
        if (looksLikeCompilation(title) || !isSongLength(durationSeconds)) {
            return false
        }
        val artistCompact = compact(artist)
        val titleCompact = compact(title)
        return uploaderMatchesArtist(artist, uploader) ||
            (artistCompact.isNotEmpty() && titleCompact.contains(artistCompact))
    }

    /** Character-level similarity for recovering misheard artist names from the local library. */
    fun compactNameSimilarity(left: String, right: String): Double {
        val a = compact(left)
        val b = compact(right)
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0
        }
        if (a == b) {
            return 1.0
        }
        val maxLength = maxOf(a.length, b.length)
        return 1.0 - levenshtein(a, b).toDouble() / maxLength
    }

    private fun compact(value: String): String =
        MetadataNormalizer.normalizeTitle(value).replace(" ", "")

    private fun levenshtein(left: String, right: String): Int {
        var previous = IntArray(right.length + 1) { it }
        for (i in 1..left.length) {
            val current = IntArray(right.length + 1)
            current[0] = i
            for (j in 1..right.length) {
                val substitution = previous[j - 1] +
                    if (left[i - 1] == right[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    substitution
                )
            }
            previous = current
        }
        return previous[right.length]
    }

    private fun tokens(value: String): Set<String> =
        MetadataNormalizer.normalizeTitle(value)
            .split(' ')
            .asSequence()
            .filter { it.isNotBlank() && it !in ignoredTokens }
            .toSet()
}
