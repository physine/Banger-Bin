package org.schabi.newpipe.music.discovery

import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.MetadataNormalizer
import org.schabi.newpipe.music.data.library.VersionTagJson
import org.schabi.newpipe.music.enrichment.DeepSeekPreFilter
import org.schabi.newpipe.music.enrichment.DeepSeekTaxonomy
import java.util.Locale

/**
 * Version descriptors are kept out of genre matching and are compared separately so a Slowed,
 * Reverb, Live or Remix upload is never treated as the same recording as its plain version.
 */
object DiscoveryVersionTags {

    private val compound = Regex(
        "(?i)slowed\\s*(?:\\+|&|and)?\\s*reverb"
    )
    private val phrases: List<Pair<String, String>> = listOf(
        "radio edit" to "Radio Edit",
        "sped up" to "Sped Up",
        "spedup" to "Sped Up",
        "speed up" to "Sped Up",
        "lo-fi" to "Lo-Fi",
        "lo fi" to "Lo-Fi",
        "lofi" to "Lo-Fi",
        "instrumental" to "Instrumental",
        "karaoke" to "Karaoke",
        "acoustic" to "Acoustic",
        "extended" to "Extended",
        "remix" to "Remix",
        "slowed" to "Slowed",
        "reverb" to "Reverb",
        "live" to "Live",
        "cover" to "Cover",
        "demo" to "Demo",
        "edit" to "Edit"
    )

    /**
     * Extracts canonical version tags from a title, query or track name. Full scanning is done
     * inside brackets, while unbracketed text is only examined at the end or in a trailing
     * hyphen/pipe segment so ordinary titles such as "Live Forever" are not misread as Live takes.
     */
    fun extract(text: String?): Set<String> {
        if (text.isNullOrBlank()) {
            return emptySet()
        }
        val lower = text.lowercase(Locale.ROOT)
        val found = LinkedHashSet<String>()
        bracketSegments(lower).forEach { found += scanAll(it) }
        val segments = lower.split(SEPARATOR)
        if (segments.size > 1) {
            segments.drop(1).forEach { segment ->
                found += suffixTags(segment)
                found += exactOrLiveContext(segment)
            }
        }
        found += suffixTags(lower)
        return normalize(found)
    }

    private val SEPARATOR = Regex("\\s+[-–—|]\\s+|\\s*:\\s+")
    private val BRACKETS = Regex("[\\(\\[\\{]([^\\)\\]\\}]+)[\\)\\]\\}]")
    private val LIVE_CONTEXT = Regex(
        "(?i)(?:^|\\s)live(?:\\s+(?:at|in|from|on|session|version|performance)\\b|\\s*$)"
    )
    private val compoundPhrases = listOf(
        "slowed + reverb" to "Slowed + Reverb",
        "slowed and reverb" to "Slowed + Reverb",
        "slowed & reverb" to "Slowed + Reverb",
        "slowed reverb" to "Slowed + Reverb"
    )

    private fun bracketSegments(text: String): List<String> =
        BRACKETS.findAll(text).mapNotNull { it.groupValues.getOrNull(1) }.toList()

    private fun scanAll(segment: String): Set<String> {
        var remaining = " $segment "
        val found = LinkedHashSet<String>()
        if (compound.containsMatchIn(remaining)) {
            found.add("Slowed + Reverb")
            remaining = compound.replace(remaining, " ")
        }
        phrases.forEach { (phrase, canonical) ->
            val regex = Regex("(?<![a-z0-9])${Regex.escape(phrase)}(?![a-z0-9])")
            if (regex.containsMatchIn(remaining)) {
                found.add(canonical)
                remaining = regex.replace(remaining, " ")
            }
        }
        return found
    }

    /** Matches version phrases that form the end of a title/segment, removing each match in turn. */
    private fun suffixTags(text: String): Set<String> {
        var remaining = text.trim().trimEnd { it.isWhitespace() || it in ".,;:!?)]}" }
        val found = LinkedHashSet<String>()
        var changed = true
        while (changed) {
            changed = false
            for ((phrase, canonical) in sortedPhrases) {
                val regex = Regex("(?<![a-z0-9])${Regex.escape(phrase)}[\\s\\p{Punct}]*$")
                if (regex.containsMatchIn(remaining)) {
                    found.add(canonical)
                    remaining = regex.replace(remaining, " ").trim()
                    changed = true
                    break
                }
            }
        }
        return found
    }

    private fun exactOrLiveContext(segment: String): Set<String> {
        val trimmed = segment.trim().trim(' ', '-', '–', '—', '|', ':', ',', '.')
        val found = LinkedHashSet<String>()
        sortedPhrases.forEach { (phrase, canonical) ->
            if (trimmed == phrase) {
                found.add(canonical)
            }
        }
        if (LIVE_CONTEXT.containsMatchIn(trimmed)) {
            found.add("Live")
        }
        return found
    }

    private val sortedPhrases: List<Pair<String, String>> =
        (compoundPhrases + phrases).sortedByDescending { it.first.length }

    /** Canonical casing, dedupe and compound collapse (Slowed + Reverb wins over its parts). */
    fun normalize(tags: Collection<String>): Set<String> {
        val result = LinkedHashSet<String>()
        tags.forEach { raw ->
            DeepSeekTaxonomy.canonicalVersionTag(raw)?.let { result.add(it) }
        }
        if ("Slowed + Reverb" in result) {
            result.remove("Slowed")
            result.remove("Reverb")
        } else if ("Slowed" in result && "Reverb" in result) {
            result.remove("Slowed")
            result.remove("Reverb")
            result.add("Slowed + Reverb")
        }
        return result
    }

    fun fromTrack(track: TrackEntity): Set<String> = normalize(
        VersionTagJson.decode(track.versionTagsJson) +
            extract(track.title) + extract(track.rawTitle) + extract(track.cleanTitle)
    )

    fun same(left: Set<String>, right: Set<String>): Boolean = normalize(left) == normalize(right)
}

/**
 * Fuzzy title/artist scoring used by the resolution/dedupe guard. Duration is a smaller signal
 * with the required ±5 second bonus; missing durations neither help nor block a match.
 */
object DiscoveryMatch {

    const val RESOLVE_THRESHOLD = 0.50
    const val LIBRARY_THRESHOLD = 0.58

    private val ignoredTokens = setOf(
        "the", "a", "an", "and", "feat", "ft", "featuring", "with",
        "official", "video", "audio", "lyrics", "lyric", "hd", "remastered", "remaster"
    )

    private fun tokens(text: String): Set<String> {
        val cleaned = DeepSeekPreFilter.stripNoise(text)
        val normalized = MetadataNormalizer.normalizeTitle(cleaned).ifBlank {
            MetadataNormalizer.normalizeName(cleaned)
        }
        return normalized.split(' ')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in ignoredTokens }
            .toSet()
    }

    fun titleSimilarity(a: String, b: String): Double {
        val left = tokens(a)
        val right = tokens(b)
        if (left.isEmpty() || right.isEmpty()) {
            return 0.0
        }
        if (left == right) {
            return 1.0
        }
        val intersection = left.intersect(right).size
        if (intersection == 0) {
            return 0.0
        }
        val smaller = minOf(left.size, right.size)
        if (intersection == smaller) {
            return 0.85
        }
        return intersection.toDouble() / left.union(right).size
    }

    fun artistSimilarity(candidateArtist: String, resultArtist: String, resultTitle: String): Double {
        val candidate = tokens(candidateArtist)
        if (candidate.isEmpty()) {
            return 0.5
        }
        val artist = tokens(resultArtist)
        val title = tokens(resultTitle)
        val direct = if (artist.isEmpty()) {
            0.0
        } else if (candidate == artist) {
            1.0
        } else {
            candidate.intersect(artist).size.toDouble() / candidate.union(artist).size
        }
        val inTitle = if (candidate.isNotEmpty() && candidate.all { it in title }) 1.0 else 0.0
        return maxOf(direct, inTitle * 0.95)
    }

    fun durationScore(hintSec: Long?, resultSec: Long?): Double {
        if (hintSec == null || resultSec == null || hintSec <= 0 || resultSec <= 0) {
            return 0.5
        }
        val diff = kotlin.math.abs(hintSec - resultSec)
        return when {
            diff <= 5 -> 1.0
            diff <= 15 -> 0.5
            diff <= 30 -> 0.25
            else -> 0.0
        }
    }

    /** Missing durations are neutral; known durations must agree within the ±5 second window. */
    fun durationCompatible(hintSec: Long?, resultSec: Long?): Boolean {
        if (hintSec == null || resultSec == null || hintSec <= 0 || resultSec <= 0) {
            return true
        }
        return kotlin.math.abs(hintSec - resultSec) <= 5L
    }

    /** A known artist must have some support in the result artist or title before it can match. */
    fun artistCompatible(
        candidateArtist: String,
        resultArtist: String,
        resultTitle: String
    ): Boolean {
        if (candidateArtist.isBlank()) {
            return true
        }
        return artistSimilarity(candidateArtist, resultArtist, resultTitle) >= 0.2
    }

    fun score(
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationSec: Long?,
        resultTitle: String,
        resultArtist: String,
        resultDurationSec: Long?
    ): Double {
        val title = titleSimilarity(candidateTitle, resultTitle)
        val artist = artistSimilarity(candidateArtist, resultArtist, resultTitle)
        val duration = durationScore(candidateDurationSec, resultDurationSec)
        return 0.6 * title + 0.3 * artist + 0.1 * duration
    }

    fun scoreTrack(
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationSec: Long?,
        track: TrackEntity
    ): Double = score(
        candidateTitle,
        candidateArtist,
        candidateDurationSec,
        track.title,
        track.primaryArtistName ?: track.artist,
        if (track.durationMs > 0) track.durationMs / 1000 else null
    )
}
