package org.schabi.newpipe.music.stream

import android.content.Context
import com.google.android.exoplayer2.source.MediaSource
import com.google.android.exoplayer2.upstream.DefaultBandwidthMeter
import org.schabi.newpipe.DownloaderImpl
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.bilibili.BilibiliService
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.quality.AudioCodec
import org.schabi.newpipe.music.quality.AudioQuality
import org.schabi.newpipe.music.quality.StreamQualityMapper
import org.schabi.newpipe.player.helper.PlayerDataSource
import org.schabi.newpipe.player.resolver.AudioPlaybackResolver
import org.schabi.newpipe.util.AudioStreamSelector
import org.schabi.newpipe.util.ExtractorHelper
import org.schabi.newpipe.util.StreamFilters
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class ResolvedAudio(
    val mediaSource: MediaSource,
    val durationMs: Long,
    val streamInfo: StreamInfo,
    /** Description of the stream that [mediaSource] was built from. */
    val quality: AudioQuality
)

/** The expensive extraction result, reusable to build a fresh MediaSource for the next track. */
data class ResolvedAudioInfo(
    val streamInfo: StreamInfo,
    val durationMs: Long,
    val quality: AudioQuality
)

data class DownloadableStream(
    val url: String,
    val suffix: String,
    val mimeType: String,
    val needsAudioExtraction: Boolean,
    val headers: Map<String, String>,
    val isHls: Boolean = false,
    /** Set when the audio is only reachable through a YouTube SABR session. */
    val sabrStream: AudioStream? = null,
    /** Bitrate of the selected audio stream in bits per second; 0 for muxed fallbacks. */
    val bitrateBps: Int = 0
)

/**
 * Resolves remote songs into ExoPlayer media sources and into downloadable progressive streams.
 * Playback reuses PipePipe's [AudioPlaybackResolver] so that YouTube DASH/SABR, BiliBili and
 * NicoNico keep all of their special request handling.
 */
class AudioStreamResolver(context: Context) {

    private val appContext = context.applicationContext
    private val strings = org.schabi.newpipe.music.data.MusicLocale.localized(appContext)
    private val dataSource: PlayerDataSource by lazy {
        PlayerDataSource(
            appContext,
            DownloaderImpl.USER_AGENT,
            DefaultBandwidthMeter.Builder(appContext).build()
        )
    }

    fun loadInfo(serviceId: Int, url: String): StreamInfo =
        ExtractorHelper.getNewStreamInfo(serviceId, url)

    fun resolve(track: TrackEntity): ResolvedAudio {
        val info = resolveInfo(track)
        return ResolvedAudio(
            mediaSource = mediaSource(info.streamInfo),
            durationMs = info.durationMs,
            streamInfo = info.streamInfo,
            quality = info.quality
        )
    }

    /** Fetches the stream info/quality; used to prefetch the next queued song in the background. */
    fun resolveInfo(track: TrackEntity): ResolvedAudioInfo {
        val url = track.remoteUrl
            ?: throw IllegalStateException(strings.getString(R.string.pm_player_error_no_url))
        val info = loadInfo(track.serviceId, url)
        val duration = if (info.duration > 0) info.duration * 1000 else track.durationMs
        return ResolvedAudioInfo(info, duration, describeQuality(info))
    }

    /** Rebuilds a MediaSource from previously resolved info (cheap compared with extraction). */
    fun mediaSource(info: StreamInfo): MediaSource =
        AudioPlaybackResolver(appContext, dataSource).resolve(info)
            ?: throw IllegalStateException(
                strings.getString(R.string.pm_player_error_no_audio)
            )

    /**
     * Mirrors the filtering and selection that [AudioPlaybackResolver] applies so the badge names
     * the stream ExoPlayer is actually given, including the same language/quality preference and
     * unsupported-format filtering. Falls back to the highest-bitrate audio stream for live or
     * unusual infos where the selector cannot pick one.
     */
    private fun describeQuality(info: StreamInfo): AudioQuality {
        val source = StreamQualityMapper.sourceOf(info.serviceId)
        val streams = ArrayList<AudioStream>(info.audioStreams)
        runCatching { StreamFilters.removeTorrentStreams(streams) }
        val supported = runCatching {
            StreamFilters.filterUnsupportedFormats(streams, appContext)
        }.getOrElse { streams }
        val index = runCatching {
            AudioStreamSelector.getAudioFormatIndex(appContext, supported, null)
        }.getOrDefault(-1)
        val selected = supported.getOrNull(index)
            ?: info.audioStreams.maxByOrNull { maxOf(it.bitrate, it.averageBitrate) }
            ?: return AudioQuality(source)
        val bitrate = maxOf(selected.bitrate, selected.averageBitrate)
        return StreamQualityMapper.describe(source, selected.codec, selected.format, bitrate)
    }

    /**
     * Picks a directly downloadable audio stream. Progressive audio is preferred; when a service
     * only exposes a muxed progressive video the worker extracts the audio track with FFmpeg.
     */
    fun pickDownloadStream(info: StreamInfo, quality: String): DownloadableStream? {
        val audioCandidates = info.audioStreams.filter { stream ->
            runCatching {
                stream.isUrl &&
                    stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                    stream.content.startsWith("http")
            }.getOrDefault(false)
        }
        val audio = chooseByQuality(audioCandidates, quality)
        if (audio != null) {
            val (url, headers) = prepareUrl(audio.content, info.serviceId)
            return DownloadableStream(
                url = url,
                suffix = audio.format?.suffix ?: "m4a",
                mimeType = audio.format?.mimeType ?: "audio/mp4",
                needsAudioExtraction = false,
                headers = headers,
                bitrateBps = bitrateOf(audio)
            )
        }

        val hls = info.audioStreams
            .filter { stream ->
                runCatching {
                    stream.isUrl &&
                        stream.deliveryMethod == DeliveryMethod.HLS &&
                        stream.content.startsWith("http")
                }.getOrDefault(false)
            }
            .maxByOrNull { maxOf(it.bitrate, it.averageBitrate) }
        if (hls != null) {
            val (url, headers) = prepareUrl(hls.content, info.serviceId)
            return DownloadableStream(
                url = url,
                suffix = hls.format?.suffix ?: "m4a",
                mimeType = hls.format?.mimeType ?: "audio/mp4",
                needsAudioExtraction = false,
                headers = headers,
                isHls = true,
                bitrateBps = bitrateOf(hls)
            )
        }

        // YouTube only serves SABR audio now; it has no URL and is fetched segment by segment.
        val sabrCandidates = info.audioStreams.filter { stream ->
            stream.deliveryMethod == DeliveryMethod.SABR &&
                stream.deliveryMethodInfo is YoutubeSabrInfo &&
                stream.format != null
        }
        val sabr = chooseByQuality(preferPlaybackTrack(sabrCandidates), quality)
        if (sabr != null) {
            val suffix = sabr.format?.suffix ?: "m4a"
            return DownloadableStream(
                url = "",
                suffix = suffix,
                mimeType = sabr.format?.mimeType ?: "audio/mp4",
                needsAudioExtraction = false,
                headers = emptyMap(),
                sabrStream = sabr,
                bitrateBps = bitrateOf(sabr)
            )
        }

        // BiliBili exposes a complete fragmented MP4 audio file at the audio stream URL, so a
        // plain download works even though playback uses a generated DASH manifest.
        if (info.serviceId == ServiceList.BiliBili.serviceId) {
            val dashAudio = info.audioStreams
                .filter { runCatching { it.isUrl && it.content.startsWith("http") }
                    .getOrDefault(false) }
                .maxByOrNull { maxOf(it.bitrate, it.averageBitrate) }
            if (dashAudio != null) {
                val (url, headers) = prepareUrl(dashAudio.content, info.serviceId)
                return DownloadableStream(
                    url = url,
                    suffix = "m4a",
                    mimeType = "audio/mp4",
                    needsAudioExtraction = false,
                    headers = headers,
                    bitrateBps = bitrateOf(dashAudio)
                )
            }
        }

        val muxed = info.videoStreams
            .filter { stream ->
                runCatching {
                    !stream.isVideoOnly &&
                        stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                        stream.content.startsWith("http")
                }.getOrDefault(false)
            }
            .maxByOrNull { it.bitrate }
            ?: return null

        val (url, headers) = prepareUrl(muxed.content, info.serviceId)
        val sourceSuffix = muxed.format?.suffix ?: "mp4"
        return DownloadableStream(
            url = url,
            suffix = if (sourceSuffix == "webm") "webm" else "m4a",
            mimeType = if (sourceSuffix == "webm") "audio/webm" else "audio/mp4",
            needsAudioExtraction = true,
            headers = headers,
            bitrateBps = 0
        )
    }

    private fun bitrateOf(stream: AudioStream): Int =
        maxOf(stream.bitrate, stream.averageBitrate).coerceAtLeast(0)

    private fun chooseByQuality(streams: List<AudioStream>, quality: String): AudioStream? {
        if (streams.isEmpty()) {
            return null
        }
        // Bitrate decides first. On equal bitrate prefer Opus over AAC over Vorbis/MP3, so a
        // YouTube-only download never picks itag 140 AAC over itag 251 Opus just by list order.
        val sorted = streams.sortedWith(
            compareByDescending<AudioStream> { bitrateOf(it) }
                .thenByDescending { codecRank(it) }
        )
        return when (quality) {
            "low" -> sorted.last()
            "medium" -> sorted.minByOrNull {
                kotlin.math.abs(bitrateOf(it) - 128_000)
            }
            else -> sorted.first()
        }
    }

    private fun codecRank(stream: AudioStream): Int {
        val codec = AudioCodec.fromCodecName(stream.codec)
            ?: StreamQualityMapper.codecOf(stream.format)
        return when (codec) {
            AudioCodec.FLAC, AudioCodec.WAV, AudioCodec.ALAC -> 5
            AudioCodec.OPUS -> 4
            AudioCodec.AAC -> 3
            AudioCodec.VORBIS -> 2
            AudioCodec.MP3 -> 1
            null -> 0
        }
    }

    /**
     * Multi-language videos expose one SABR audio format per track. Keep the track playback would
     * pick so a dubbed version is not downloaded just because it has a higher bitrate.
     */
    private fun preferPlaybackTrack(streams: List<AudioStream>): List<AudioStream> {
        if (streams.isEmpty()) {
            return streams
        }
        val index = AudioStreamSelector.getDefaultAudioFormat(appContext, streams)
        val trackId = streams.getOrNull(index)?.audioTrackId ?: return streams
        return streams.filter { it.audioTrackId == trackId }.ifEmpty { streams }
    }

    private fun prepareUrl(raw: String, serviceId: Int): Pair<String, Map<String, String>> {
        var url = raw
        var cookie: String? = null
        val marker = "#cookie="
        if (url.contains(marker)) {
            val parts = url.split(marker)
            url = parts[0]
            cookie = runCatching {
                URLDecoder.decode(parts[1].split("&length=")[0], StandardCharsets.UTF_8.name())
            }.getOrNull()
        }
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = DownloaderImpl.USER_AGENT
        headers["Accept-Encoding"] = "identity"
        headers["Range"] = "bytes=0-"
        if (serviceId == ServiceList.BiliBili.serviceId) {
            // BiliBili's CDN validates the same browser-like context that was used to obtain the
            // stream URL. Under IP risk control the URL is also bound to the logged-in session,
            // so the cookie must be sent with the media request itself, not only while parsing.
            headers["Referer"] = BilibiliService.WWW_REFERER
            headers["Origin"] = "https://www.bilibili.com"
            headers["Accept-Language"] = "zh-CN,zh;q=0.9"
            if (ServiceList.BiliBili.hasTokens()) {
                headers["Cookie"] = ServiceList.BiliBili.getTokens()
            }
        }
        if (serviceId == ServiceList.NicoNico.serviceId) {
            val nicoCookie = cookie?.takeIf { it.isNotBlank() }
                ?: ServiceList.NicoNico.getTokens()?.takeIf { it.isNotBlank() }
            if (nicoCookie != null) {
                headers["Cookie"] = nicoCookie
            }
        }
        return url to headers
    }
}
