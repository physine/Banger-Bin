package org.schabi.newpipe.music.quality

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList

/** Maps extractor service ids and stream descriptions to the Phase 1 quality model. */
object StreamQualityMapper {

    fun sourceOf(serviceId: Int): PlaybackSource = when (serviceId) {
        ServiceList.YouTube.serviceId -> PlaybackSource.YOUTUBE
        ServiceList.SoundCloud.serviceId -> PlaybackSource.SOUNDCLOUD
        ServiceList.Bandcamp.serviceId -> PlaybackSource.BANDCAMP
        ServiceList.BiliBili.serviceId -> PlaybackSource.BILIBILI
        ServiceList.NicoNico.serviceId -> PlaybackSource.NICONICO
        ServiceList.PeerTube.serviceId -> PlaybackSource.PEERTUBE
        ServiceList.MediaCCC.serviceId -> PlaybackSource.MEDIA_CCC
        else -> PlaybackSource.OTHER
    }

    fun describe(
        serviceId: Int,
        codecName: String?,
        format: MediaFormat?,
        bitrateBps: Int
    ): AudioQuality = describe(sourceOf(serviceId), codecName, format, bitrateBps)

    fun describe(
        source: PlaybackSource,
        codecName: String?,
        format: MediaFormat?,
        bitrateBps: Int
    ): AudioQuality = AudioQuality(
        source = source,
        codec = AudioCodec.fromCodecName(codecName) ?: codecOf(format),
        bitrateKbps = AudioQuality.bitrateKbps(bitrateBps)
    )

    private fun codecOf(format: MediaFormat?): AudioCodec? = when (format) {
        MediaFormat.OPUS, MediaFormat.WEBMA_OPUS -> AudioCodec.OPUS
        MediaFormat.M4A -> AudioCodec.AAC
        MediaFormat.MP3 -> AudioCodec.MP3
        MediaFormat.OGG, MediaFormat.WEBMA -> AudioCodec.VORBIS
        else -> null
    }
}
