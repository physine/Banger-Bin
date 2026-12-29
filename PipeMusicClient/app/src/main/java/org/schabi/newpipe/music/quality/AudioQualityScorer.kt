package org.schabi.newpipe.music.quality

import kotlin.math.ln

/** Facts about a physical file used to rank copies of the same logical recording. */
data class QualityProfile(
    val source: PlaybackSource,
    val isLossless: Boolean = false,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val channels: Int? = null,
    val fileSizeBytes: Long = 0L,
    val hasArtwork: Boolean = false,
    val hasLyrics: Boolean = false,
    val metadataCompleteness: Float = 0f
)

/**
 * Deterministic quality ranking used to choose the canonical physical file of a track.
 *
 * The source ticks follow [PlaybackSource.defaultPriority] exactly, so the effective order is
 * local lossless > local lossy > Bandcamp > SoundCloud > Deezer > YouTube > other services.
 * Within one source, lossless beats lossy, higher bitrate beats lower bitrate, and the remaining
 * terms break ties in the order file size, sample rate, channels and metadata richness.
 */
object AudioQualityScorer {

    const val LOSSLESS_BONUS = 10_000_000.0
    const val SOURCE_TIER_STEP = 100_000_000.0
    const val BITRATE_STEP = 1_000.0
    private const val MAX_TRACKED_BITRATE_KBPS = 2_000
    private const val MAX_TIE_BYTES = 10_000_000_000L

    fun sourcePriority(source: PlaybackSource): Int {
        val index = PlaybackSource.defaultPriority.indexOf(source)
        return PlaybackSource.defaultPriority.size - index.coerceAtLeast(0)
    }

    fun score(profile: QualityProfile): Double {
        val tier = sourcePriority(profile.source)
        val lossless = if (profile.isLossless) LOSSLESS_BONUS else 0.0
        val bitrate = (profile.bitrateKbps ?: 0)
            .coerceIn(0, MAX_TRACKED_BITRATE_KBPS) * BITRATE_STEP
        val sizeTie = profile.fileSizeBytes.coerceIn(0, MAX_TIE_BYTES) / 1_000_000_000.0
        val sampleRateTie = profile.sampleRateHz.orZero().coerceIn(0, 192_000) / 192_000.0 * 0.99
        val channelTie = profile.channels.orZero().coerceIn(0, 8) / 8.0 * 0.099
        val metadata = (
            (if (profile.hasArtwork) 0.5 else 0.0) +
                (if (profile.hasLyrics) 0.25 else 0.0) +
                profile.metadataCompleteness.coerceIn(0f, 1f) * 0.25
            ) * 0.0099
        return tier * SOURCE_TIER_STEP + lossless + bitrate + ln(1.0 + sizeTie) +
            sampleRateTie + channelTie + metadata
    }

    private fun Int?.orZero(): Int = this ?: 0
}
