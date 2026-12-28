package org.schabi.newpipe.music.quality

import java.util.Locale

/** Audio codecs the quality badge understands. Lossless codecs never show a bitrate. */
enum class AudioCodec(val displayName: String, val lossless: Boolean = false) {
    FLAC("FLAC", lossless = true),
    WAV("WAV", lossless = true),
    ALAC("ALAC", lossless = true),
    OPUS("Opus"),
    AAC("AAC"),
    MP3("MP3"),
    VORBIS("Vorbis");

    companion object {
        fun fromMimeType(mimeType: String?): AudioCodec? {
            val value = mimeType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?: return null
            return when {
                value.contains("flac") -> FLAC
                value.contains("alac") -> ALAC
                value.contains("wav") || value.contains("wave") -> WAV
                value.contains("opus") -> OPUS
                value.contains("vorbis") -> VORBIS
                value.contains("mpeg") || value.contains("mp3") -> MP3
                value.contains("mp4") || value.contains("m4a") ||
                    value.contains("aac") || value.contains("mp4a") -> AAC
                value == "audio/webm" -> OPUS
                value == "audio/ogg" || value == "audio/oga" -> VORBIS
                else -> null
            }
        }

        /** Maps extractor/AudioStream codec strings such as `opus` or `mp4a.40.2`. */
        fun fromCodecName(codec: String?): AudioCodec? {
            val value = codec?.trim()?.lowercase(Locale.ROOT) ?: return null
            return when {
                value.contains("flac") -> FLAC
                value.contains("alac") -> ALAC
                value.contains("opus") -> OPUS
                value.contains("vorbis") -> VORBIS
                value.startsWith("mp4a") || value.contains("aac") -> AAC
                value.startsWith("mp3") || value.contains("mpeg") -> MP3
                value.contains("pcm") -> WAV
                else -> null
            }
        }

        /** Last-resort mapping from a filename or stream suffix. */
        fun fromSuffix(suffix: String?): AudioCodec? =
            when (suffix?.trim()?.lowercase(Locale.ROOT)) {
                "flac" -> FLAC
                "wav", "wave" -> WAV
                "alac" -> ALAC
                "opus" -> OPUS
                "m4a", "mp4", "aac" -> AAC
                "mp3" -> MP3
                "ogg", "oga" -> VORBIS
                else -> null
            }

        fun fromFileName(name: String?): AudioCodec? =
            fromSuffix(name?.substringAfterLast('.', ""))
    }
}
