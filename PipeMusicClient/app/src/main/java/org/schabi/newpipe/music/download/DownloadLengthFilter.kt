package org.schabi.newpipe.music.download

/**
 * Optional maximum song length for a playlist download. A limit of zero (or less) means "no
 * limit". Songs with an unknown duration (0) are kept because their size cannot be judged.
 */
object DownloadLengthFilter {

    fun longestDurationMs(durationsMs: List<Long>): Long =
        durationsMs.maxOrNull()?.coerceAtLeast(0L) ?: 0L

    fun excludedCount(durationsMs: List<Long>, maxDurationMs: Long): Int =
        if (maxDurationMs <= 0L) {
            0
        } else {
            durationsMs.count { it > maxDurationMs }
        }

    fun <T> filter(
        items: List<T>,
        maxDurationMs: Long,
        durationOf: (T) -> Long
    ): List<T> =
        if (maxDurationMs <= 0L) {
            items
        } else {
            items.filter { item ->
                val duration = durationOf(item)
                duration <= 0L || duration <= maxDurationMs
            }
        }
}
