package org.schabi.newpipe.music.quality

import java.util.Locale

/**
 * One available way to play a track. A candidate is only considered when [available] is true;
 * bitrate is in kbps and may be unknown for lossless streams.
 */
data class SourceCandidate(
    val source: PlaybackSource,
    val codec: AudioCodec? = null,
    val bitrateKbps: Int? = null,
    val available: Boolean = true
)

/**
 * Pure source-selection policy. It is intentionally independent of extractors and Android so the
 * ranking, overrides and codec tie-breaks can be unit-tested and reused by playback, downloads
 * and a later cross-source search.
 *
 * Selection:
 * 1. With an explicit override, the best available candidate of that source wins.
 * 2. Otherwise the first source in [priority] that has an available candidate wins.
 * 3. Inside one source, lossless beats lossy, then higher bitrate, then a codec preference
 *    (Opus/AAC ahead of MP3) and finally the original candidate order for stable ties.
 * A missing override falls back to the normal priority order instead of failing playback.
 */
class SourcePriorityResolver(
    priority: List<PlaybackSource> = PlaybackSource.defaultPriority
) {
    val priority: List<PlaybackSource> = normalize(priority)

    fun choose(
        candidates: List<SourceCandidate>,
        overrideSource: PlaybackSource? = null
    ): SourceCandidate? {
        val available = candidates.filter { it.available }
        if (available.isEmpty()) {
            return null
        }
        if (overrideSource != null) {
            val overridden = best(available.filter { it.source == overrideSource })
            if (overridden != null) {
                return overridden
            }
        }
        for (source in this.priority) {
            val chosen = best(available.filter { it.source == source })
            if (chosen != null) {
                return chosen
            }
        }
        return null
    }

    /** Sources that actually have an available candidate, in the order they would be tried. */
    fun orderedSources(candidates: List<SourceCandidate>): List<PlaybackSource> {
        val available = candidates.filter { it.available }.map { it.source }.toSet()
        return priority.filter { it in available }
    }

    private fun best(candidates: List<SourceCandidate>): SourceCandidate? {
        var best: SourceCandidate? = null
        for (candidate in candidates) {
            if (best == null || isBetter(candidate, best)) {
                best = candidate
            }
        }
        return best
    }

    private fun isBetter(candidate: SourceCandidate, incumbent: SourceCandidate): Boolean {
        if (candidate.codec?.lossless != incumbent.codec?.lossless) {
            return candidate.codec?.lossless == true
        }
        val candidateBitrate = candidate.bitrateKbps ?: 0
        val incumbentBitrate = incumbent.bitrateKbps ?: 0
        if (candidateBitrate != incumbentBitrate) {
            return candidateBitrate > incumbentBitrate
        }
        return codecRank(candidate.codec) > codecRank(incumbent.codec)
    }

    private fun codecRank(codec: AudioCodec?): Int = when (codec) {
        AudioCodec.FLAC -> 7
        AudioCodec.WAV -> 6
        AudioCodec.ALAC -> 5
        AudioCodec.OPUS -> 4
        AudioCodec.AAC -> 3
        AudioCodec.VORBIS -> 2
        AudioCodec.MP3 -> 1
        null -> 0
    }

    companion object {
        /** Removes duplicates, drops invalid entries and appends missing sources in default order. */
        fun normalize(priority: List<PlaybackSource>): List<PlaybackSource> {
            val result = LinkedHashSet<PlaybackSource>()
            priority.forEach { result.add(it) }
            PlaybackSource.defaultPriority.forEach { result.add(it) }
            return result.toList()
        }

        /** Parses the comma-separated value stored in preferences. */
        fun parsePreference(value: String?): List<PlaybackSource> {
            val parsed = value.orEmpty()
                .split(',')
                .mapNotNull { PlaybackSource.fromKey(it) }
            return normalize(parsed)
        }

        fun serializePreference(priority: List<PlaybackSource>): String =
            normalize(priority).joinToString(",") { it.key.lowercase(Locale.ROOT) }
    }
}
