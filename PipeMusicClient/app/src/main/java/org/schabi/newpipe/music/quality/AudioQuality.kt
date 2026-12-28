package org.schabi.newpipe.music.quality

/**
 * A user-facing description of the audio actually selected for playback or download. This is a
 * label, not a policy: source selection lives in [SourcePriorityResolver].
 */
data class AudioQuality(
    val source: PlaybackSource,
    val codec: AudioCodec? = null,
    val bitrateKbps: Int? = null
) {
    val isLossless: Boolean get() = codec?.lossless == true

    /** Stable fallback used in logs and tests; the UI localises each part itself. */
    fun shortLabel(): String = buildString {
        append(source.key)
        codec?.let { append(" ").append(it.displayName) }
        when {
            isLossless -> append(" lossless")
            bitrateKbps != null -> append(" ").append(bitrateKbps).append(" kbps")
        }
    }

    companion object {
        /** Converts bits per second to a rounded kbps value, or null when unknown/invalid. */
        fun bitrateKbps(bitsPerSecond: Int): Int? {
            if (bitsPerSecond <= 0) {
                return null
            }
            return (bitsPerSecond + 500) / 1000
        }

        /** Quality of a local file, based on the stored MIME type and bitrate estimate/tag. */
        fun local(mimeType: String?, bitrateBps: Int): AudioQuality = AudioQuality(
            source = PlaybackSource.LOCAL,
            codec = AudioCodec.fromMimeType(mimeType),
            bitrateKbps = bitrateKbps(bitrateBps)
        )
    }
}
