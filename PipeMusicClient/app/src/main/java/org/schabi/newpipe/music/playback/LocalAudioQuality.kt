package org.schabi.newpipe.music.playback

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import org.schabi.newpipe.music.quality.AudioCodec
import org.schabi.newpipe.music.quality.AudioQuality
import org.schabi.newpipe.music.quality.PlaybackSource

/**
 * Describes the codec of the local URI that playback is about to load. The stored MIME type is
 * the fallback; reading the first track's MIME type catches containers such as M4A that can hold
 * either AAC or ALAC and lets the badge say which one is really playing.
 */
object LocalAudioQuality {

    fun describe(
        context: Context,
        uri: Uri,
        fallbackMimeType: String?,
        bitrateBps: Int
    ): AudioQuality {
        val detected = detectMimeType(context, uri)
            ?.let { AudioCodec.fromMimeType(it) }
        return AudioQuality(
            source = PlaybackSource.LOCAL,
            codec = detected ?: AudioCodec.fromMimeType(fallbackMimeType),
            bitrateKbps = AudioQuality.bitrateKbps(bitrateBps)
        )
    }

    private fun detectMimeType(context: Context, uri: Uri): String? {
        val extractor = MediaExtractor()
        return try {
            val path = uri.path
            if ((uri.scheme == "file" || uri.scheme == null) && !path.isNullOrBlank()) {
                extractor.setDataSource(path)
            } else {
                extractor.setDataSource(context, uri, null)
            }
            if (extractor.trackCount <= 0) {
                return null
            }
            extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME)
        } catch (error: Exception) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }
}
