package org.schabi.newpipe.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.music.quality.AudioCodec
import org.schabi.newpipe.music.quality.AudioQuality
import org.schabi.newpipe.music.quality.PlaybackSource
import org.schabi.newpipe.music.quality.SourceCandidate
import org.schabi.newpipe.music.quality.SourcePriorityResolver
import org.schabi.newpipe.music.quality.StreamQualityMapper

class SourcePriorityResolverTest {

    private val resolver = SourcePriorityResolver()

    @Test
    fun defaultPriorityPutsLocalThenPurchasedThenStreamingLossyFirst() {
        val candidates = listOf(
            SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.OPUS, 160),
            SourceCandidate(PlaybackSource.SOUNDCLOUD, AudioCodec.AAC, 256),
            SourceCandidate(PlaybackSource.BANDCAMP, AudioCodec.FLAC),
            SourceCandidate(PlaybackSource.LOCAL, AudioCodec.FLAC)
        )

        val chosen = resolver.choose(candidates)

        assertEquals(PlaybackSource.LOCAL, chosen?.source)
        assertEquals(AudioCodec.FLAC, chosen?.codec)
        assertEquals(
            listOf(
                PlaybackSource.LOCAL,
                PlaybackSource.BANDCAMP,
                PlaybackSource.SOUNDCLOUD,
                PlaybackSource.YOUTUBE
            ),
            resolver.orderedSources(candidates)
        )
    }

    @Test
    fun unavailableCandidatesAreSkipped() {
        val candidates = listOf(
            SourceCandidate(PlaybackSource.LOCAL, AudioCodec.FLAC, available = false),
            SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.AAC, 128)
        )

        assertEquals(PlaybackSource.YOUTUBE, resolver.choose(candidates)?.source)
        assertNull(resolver.choose(candidates.map { it.copy(available = false) }))
    }

    @Test
    fun perTrackOverrideWinsWhenAvailableAndFallsBackOtherwise() {
        val candidates = listOf(
            SourceCandidate(PlaybackSource.LOCAL, AudioCodec.FLAC),
            SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.OPUS, 160)
        )

        val overridden = resolver.choose(candidates, overrideSource = PlaybackSource.YOUTUBE)
        assertEquals(PlaybackSource.YOUTUBE, overridden?.source)

        val missingOverride = resolver.choose(candidates, overrideSource = PlaybackSource.DEEZER)
        assertEquals(PlaybackSource.LOCAL, missingOverride?.source)
    }

    @Test
    fun customPriorityIsHonouredAndCompletedWithMissingSources() {
        val custom = SourcePriorityResolver(
            listOf(PlaybackSource.YOUTUBE, PlaybackSource.BANDCAMP)
        )
        val candidates = listOf(
            SourceCandidate(PlaybackSource.LOCAL, AudioCodec.FLAC),
            SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.OPUS, 160),
            SourceCandidate(PlaybackSource.BANDCAMP, AudioCodec.AAC, 256)
        )

        assertEquals(PlaybackSource.YOUTUBE, custom.choose(candidates)?.source)
        assertEquals(PlaybackSource.YOUTUBE, custom.priority.first())
        assertEquals(custom.priority.size, PlaybackSource.entries.size)
    }

    @Test
    fun withinOneSourceLosslessThenBitrateThenCodecPreferenceWins() {
        val lossless = resolver.choose(
            listOf(
                SourceCandidate(PlaybackSource.LOCAL, AudioCodec.MP3, 320),
                SourceCandidate(PlaybackSource.LOCAL, AudioCodec.WAV, 0)
            )
        )
        assertEquals(AudioCodec.WAV, lossless?.codec)

        val youtube = resolver.choose(
            listOf(
                SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.AAC, 140),
                SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.OPUS, 160),
                SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.AAC, 128)
            )
        )
        assertEquals(AudioCodec.OPUS, youtube?.codec)
        assertEquals(160, youtube?.bitrateKbps)
    }

    @Test
    fun equalCandidatesKeepTheirOriginalOrder() {
        val first = SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.OPUS, 160)
        val second = SourceCandidate(PlaybackSource.YOUTUBE, AudioCodec.OPUS, 160)

        val chosen = resolver.choose(listOf(first, second))

        assertEquals(first, chosen)
    }

    @Test
    fun preferenceRoundTripNormalizesUnknownAndDuplicateKeys() {
        val parsed = SourcePriorityResolver.parsePreference(
            "youtube,bogus,youtube,local"
        )
        assertEquals(
            listOf(PlaybackSource.YOUTUBE, PlaybackSource.LOCAL),
            parsed.take(2)
        )
        assertTrue(parsed.containsAll(PlaybackSource.entries))
        assertEquals(
            "youtube,local,bandcamp",
            SourcePriorityResolver
                .parsePreference(
                    SourcePriorityResolver.serializePreference(
                        listOf(
                            PlaybackSource.YOUTUBE,
                            PlaybackSource.LOCAL,
                            PlaybackSource.BANDCAMP
                        )
                    )
                )
                .take(3)
                .joinToString(",") { it.key }
        )
    }

    @Test
    fun qualityModelsDescribeCodecsLosslessAndBitrates() {
        assertEquals(AudioCodec.FLAC, AudioCodec.fromMimeType("audio/x-flac"))
        assertEquals(AudioCodec.ALAC, AudioCodec.fromMimeType("audio/alac"))
        assertEquals(AudioCodec.OPUS, AudioCodec.fromCodecName("opus"))
        assertEquals(AudioCodec.AAC, AudioCodec.fromCodecName("mp4a.40.2"))
        assertEquals(AudioCodec.AAC, AudioCodec.fromMimeType("audio/mp4"))
        assertEquals(AudioCodec.OPUS, AudioCodec.fromFileName("song.OPUS"))
        assertNull(AudioCodec.fromMimeType("audio/unknown"))

        val flac = AudioQuality.local("audio/flac", 900_000)
        assertTrue(flac.isLossless)
        assertEquals("local FLAC lossless", flac.shortLabel())
        assertFalse(AudioQuality.local("audio/mpeg", 320_000).isLossless)
        assertEquals(320, AudioQuality.bitrateKbps(319_600))
        assertNull(AudioQuality.bitrateKbps(0))
    }

    @Test
    fun streamQualityMapperUsesCodecThenFormatThenBitrate() {
        val opus = StreamQualityMapper.describe(
            PlaybackSource.YOUTUBE,
            "opus",
            MediaFormat.WEBMA_OPUS,
            159_600
        )
        assertEquals(AudioQuality(PlaybackSource.YOUTUBE, AudioCodec.OPUS, 160), opus)

        val aac = StreamQualityMapper.describe(
            PlaybackSource.YOUTUBE,
            null,
            MediaFormat.M4A,
            128_000
        )
        assertEquals(AudioCodec.AAC, aac.codec)
        assertEquals(128, aac.bitrateKbps)

        val unknown = StreamQualityMapper.describe(PlaybackSource.OTHER, null, null, -1)
        assertNull(unknown.codec)
        assertNull(unknown.bitrateKbps)
    }
}
