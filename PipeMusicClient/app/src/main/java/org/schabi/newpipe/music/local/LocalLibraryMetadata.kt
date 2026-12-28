package org.schabi.newpipe.music.local

/** Pure helpers shared by the scanner and its tests. */
object LocalLibraryMetadata {

    /**
     * Estimates a local file's average bitrate when the tags do not carry one. Returns bits per
     * second, or 0 when either input is unusable.
     */
    fun estimateBitrateBps(sizeBytes: Long, durationMs: Long): Int {
        if (sizeBytes <= 0L || durationMs <= 0L) {
            return 0
        }
        val bitsPerSecond = sizeBytes * 8_000L / durationMs
        return bitsPerSecond.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    /** File extension in lower case, without the dot, or an empty string. */
    fun extensionOf(displayName: String): String =
        displayName.substringAfterLast('.', "").lowercase()
}
