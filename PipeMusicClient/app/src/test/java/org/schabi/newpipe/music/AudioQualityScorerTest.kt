package org.schabi.newpipe.music

import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.music.quality.AudioQualityScorer
import org.schabi.newpipe.music.quality.PlaybackSource
import org.schabi.newpipe.music.quality.QualityProfile

class AudioQualityScorerTest {

    private fun profile(
        source: PlaybackSource,
        isLossless: Boolean = false,
        bitrateKbps: Int? = null,
        sampleRateHz: Int? = null,
        channels: Int? = null,
        fileSizeBytes: Long = 0,
        hasArtwork: Boolean = false,
        hasLyrics: Boolean = false
    ) = QualityProfile(
        source = source,
        isLossless = isLossless,
        bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz,
        channels = channels,
        fileSizeBytes = fileSizeBytes,
        hasArtwork = hasArtwork,
        hasLyrics = hasLyrics
    )

    private fun score(profile: QualityProfile): Double = AudioQualityScorer.score(profile)

    @Test
    fun localFlacOutranksYoutubeOpus160() {
        val flac = profile(PlaybackSource.LOCAL, isLossless = true, bitrateKbps = 900)
        val opus = profile(PlaybackSource.YOUTUBE, bitrateKbps = 160)
        assertTrue(score(flac) > score(opus))
    }

    @Test
    fun orderedSourcePriorityMatchesTheSpecification() {
        val localFlac = profile(PlaybackSource.LOCAL, isLossless = true, bitrateKbps = 900)
        val local320 = profile(PlaybackSource.LOCAL, bitrateKbps = 320)
        val bandcampPurchase = profile(PlaybackSource.BANDCAMP, isLossless = true, bitrateKbps = 900)
        val soundcloud256 = profile(PlaybackSource.SOUNDCLOUD, bitrateKbps = 256)
        val deezer320 = profile(PlaybackSource.DEEZER, bitrateKbps = 320)
        val youtubeOpus = profile(PlaybackSource.YOUTUBE, bitrateKbps = 160)
        val youtubeAac = profile(PlaybackSource.YOUTUBE, bitrateKbps = 128)
        val ordered = listOf(
            localFlac, local320, bandcampPurchase, soundcloud256, deezer320, youtubeOpus, youtubeAac
        )
        for (index in 0 until ordered.lastIndex) {
            assertTrue(
                "Expected ${ordered[index].source} > ${ordered[index + 1].source}",
                score(ordered[index]) > score(ordered[index + 1])
            )
        }
    }

    @Test
    fun losslessBeatsHighBitrateLossyWithinTheSameSource() {
        val flac = profile(PlaybackSource.LOCAL, isLossless = true, bitrateKbps = 600)
        val mp3 = profile(PlaybackSource.LOCAL, bitrateKbps = 320)
        assertTrue(score(flac) > score(mp3))
    }

    @Test
    fun higherBitrateWinsWithinTheSameSourceAndLosslessClass() {
        val opus = profile(PlaybackSource.YOUTUBE, bitrateKbps = 160)
        val aac = profile(PlaybackSource.YOUTUBE, bitrateKbps = 128)
        assertTrue(score(opus) > score(aac))
    }

    @Test
    fun sizeSampleRateAndMetadataBreakTies() {
        val base = profile(
            PlaybackSource.LOCAL,
            isLossless = true,
            bitrateKbps = 900,
            sampleRateHz = 44_100,
            channels = 2,
            fileSizeBytes = 30_000_000
        )
        val larger = base.copy(fileSizeBytes = 60_000_000)
        val higherSampleRate = base.copy(sampleRateHz = 96_000)
        val richerMetadata = base.copy(hasArtwork = true, hasLyrics = true)
        assertTrue(score(larger) > score(base))
        assertTrue(score(higherSampleRate) > score(base))
        assertTrue(score(richerMetadata) > score(base))
    }
}
