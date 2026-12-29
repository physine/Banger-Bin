package org.schabi.newpipe.music.data.library

import java.util.Locale

/**
 * Best-effort genre hints from service tags (Bandcamp tags, SoundCloud tags, YouTube keywords).
 * Only known genre words are accepted, so uploader names and unrelated keywords do not become
 * genres. The result is intentionally conservative; the manual genre editor fills in the rest.
 */
object GenreTagMatcher {

    private val aliases: List<Pair<String, String>> = listOf(
        "hip hop" to "Hip-Hop",
        "rap" to "Hip-Hop",
        "trap" to "Trap",
        "drill" to "Drill",
        "grime" to "Grime",
        "phonk" to "Phonk",
        "r and b" to "R&B",
        "r b" to "R&B",
        "rnb" to "R&B",
        "rb" to "R&B",
        "rhythm and blues" to "R&B",
        "pop" to "Pop",
        "k pop" to "K-Pop",
        "kpop" to "K-Pop",
        "j pop" to "J-Pop",
        "jpop" to "J-Pop",
        "hyperpop" to "Hyperpop",
        "rock" to "Rock",
        "metal" to "Metal",
        "heavy metal" to "Metal",
        "punk" to "Punk",
        "alternative rock" to "Alternative",
        "alternative" to "Alternative",
        "indie rock" to "Indie",
        "indie" to "Indie",
        "electronic" to "Electronic",
        "electronic dance music" to "Electronic",
        "edm" to "Electronic",
        "dance" to "Dance",
        "house" to "House",
        "techno" to "Techno",
        "trance" to "Trance",
        "dubstep" to "Dubstep",
        "drum and bass" to "Drum & Bass",
        "dnb" to "Drum & Bass",
        "ambient" to "Ambient",
        "synthwave" to "Synthwave",
        "lo fi" to "Lo-Fi",
        "lofi" to "Lo-Fi",
        "jazz" to "Jazz",
        "blues" to "Blues",
        "soul" to "Soul",
        "funk" to "Funk",
        "disco" to "Disco",
        "country" to "Country",
        "folk" to "Folk",
        "classical" to "Classical",
        "gospel" to "Gospel",
        "reggae" to "Reggae",
        "dancehall" to "Dancehall",
        "latin" to "Latin",
        "reggaeton" to "Reggaeton",
        "afrobeats" to "Afrobeats",
        "afrobeat" to "Afrobeats",
        "soundtrack" to "Soundtrack"
    ).map { (alias, genre) -> normalize(alias) to genre }
        .sortedByDescending { (alias, _) -> alias.length }

    private const val MAX_GENRES = 4

    fun fromTags(tags: Iterable<String>): List<String> {
        val found = LinkedHashMap<String, String>()
        for (tag in tags) {
            var remaining = " ${normalize(tag)} "
            if (remaining.isBlank()) {
                continue
            }
            for ((alias, genre) in aliases) {
                val needle = " $alias "
                if (remaining.contains(needle)) {
                    found.putIfAbsent(genre, genre)
                    remaining = remaining.replace(needle, " ")
                    if (found.size >= MAX_GENRES) {
                        return found.values.toList()
                    }
                }
            }
        }
        return found.values.toList()
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace("&", " and ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
