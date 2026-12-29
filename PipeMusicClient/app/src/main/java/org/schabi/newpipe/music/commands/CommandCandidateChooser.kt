package org.schabi.newpipe.music.commands

import org.schabi.newpipe.music.data.library.MetadataNormalizer

/**
 * Detects the common ambiguous case where several plausible results share the same normalized
 * title but belong to different artists. Returns at most three choices (one per artist) so the UI
 * can ask the listener which one they meant; everything else is handled by normal fuzzy ranking.
 */
object CommandCandidateChooser {

    fun <T> ambiguousGroup(
        candidates: List<T>,
        title: (T) -> String,
        artist: (T) -> String
    ): List<T>? {
        if (candidates.size < 2) {
            return null
        }
        val groups = LinkedHashMap<String, MutableList<T>>()
        candidates.forEach { candidate ->
            val key = MetadataNormalizer.normalizeTitle(title(candidate))
            groups.getOrPut(key) { ArrayList() }.add(candidate)
        }
        val colliding = groups.values.firstOrNull { group ->
            group.map { MetadataNormalizer.normalizeName(artist(it)) }.distinct().size >= 2
        } ?: return null
        val picked = ArrayList<T>()
        val seenArtists = HashSet<String>()
        colliding.forEach { candidate ->
            if (picked.size >= MAX_CHOICES) {
                return@forEach
            }
            if (seenArtists.add(MetadataNormalizer.normalizeName(artist(candidate)))) {
                picked += candidate
            }
        }
        return picked.takeIf { it.size >= 2 }
    }

    private const val MAX_CHOICES = 3
}
