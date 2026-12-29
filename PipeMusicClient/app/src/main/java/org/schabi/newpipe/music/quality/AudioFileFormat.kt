package org.schabi.newpipe.music.quality

/** Lightweight MIME/path based format inspection for legacy data and repository writes. */
object AudioFileFormat {

    private val losslessMimeMarkers = listOf("flac", "wav", "alac", "aiff", "aif", "dsd", "pcm", "ape")
    private val losslessExtensions = listOf(".flac", ".wav", ".aiff", ".aif", ".alac", ".ape", ".dsf", ".dff")

    fun isLossless(mimeType: String?, uri: String?): Boolean {
        val mime = mimeType.orEmpty().lowercase()
        if (losslessMimeMarkers.any { mime.contains(it) }) {
            return true
        }
        val path = uri.orEmpty().lowercase().substringBefore('?')
        return losslessExtensions.any { path.endsWith(it) || path.contains("$it/") }
    }

    fun codec(mimeType: String?, uri: String?): String? {
        val mime = mimeType.orEmpty().lowercase()
        val path = uri.orEmpty().lowercase().substringBefore('?')
        return when {
            mime.contains("flac") || path.contains(".flac") -> "FLAC"
            mime.contains("wav") || path.contains(".wav") -> "WAV"
            mime.contains("aiff") || path.contains(".aiff") || path.contains(".aif") -> "AIFF"
            mime.contains("alac") || path.contains(".alac") -> "ALAC"
            mime.contains("opus") || path.contains(".opus") -> "OPUS"
            mime.contains("vorbis") || path.contains(".ogg") || path.contains(".oga") -> "VORBIS"
            mime.contains("mpeg") || mime.contains("mp3") || path.contains(".mp3") -> "MP3"
            mime.contains("aac") || mime.contains("mp4") || mime.contains("m4a") ||
                path.contains(".m4a") || path.contains(".aac") -> "AAC"
            else -> null
        }
    }

    /** Existing bitrates are stored in bits per second; quality scores use kbps. */
    fun bitrateKbps(bitrateBps: Int): Int? =
        if (bitrateBps > 0) (bitrateBps + 500) / 1000 else null
}
