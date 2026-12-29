package org.schabi.newpipe.music.local

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import java.io.File

data class AudioMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val artwork: ByteArray?,
    /** Bitrate from the file's metadata in bits per second, 0 when unavailable. */
    val bitrateBps: Int = 0,
    /** Raw genre tag (possibly a list separated by commas or semicolons), or null. */
    val genre: String? = null,
    /** Year from the file's embedded tags, when it is a plausible four-digit year. */
    val year: Int? = null
)

object AudioMetadataReader {

    private const val TAG = "MusicImport"

    /** Reads metadata from an app-private file (legacy imports, merged songs, downloads). */
    fun read(
        file: File,
        fallbackTitle: String,
        fallbackAlbum: String,
        fallbackArtist: String
    ): AudioMetadata = readWith(
        fallbackTitle = fallbackTitle,
        fallbackAlbum = fallbackAlbum,
        fallbackArtist = fallbackArtist,
        label = file.name,
        open = { it.setDataSource(file.absolutePath) }
    )

    /**
     * Reads metadata straight from a SAF document. The audio bytes are not copied; only the
     * metadata and optional embedded picture are read through the content resolver.
     */
    fun read(
        context: Context,
        uri: Uri,
        fallbackTitle: String,
        fallbackAlbum: String,
        fallbackArtist: String
    ): AudioMetadata = readWith(
        fallbackTitle = fallbackTitle,
        fallbackAlbum = fallbackAlbum,
        fallbackArtist = fallbackArtist,
        label = "document",
        open = { it.setDataSource(context, uri) }
    )

    private fun readWith(
        fallbackTitle: String,
        fallbackAlbum: String,
        fallbackArtist: String,
        label: String,
        open: (MediaMetadataRetriever) -> Unit
    ): AudioMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            open(retriever)
            val title = retriever.text(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: fallbackTitle
            val artist = retriever.text(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: retriever.text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                ?: fallbackArtist
            val album = retriever.text(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?: fallbackAlbum
            val duration = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val bitrate = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()
                ?: 0
            val genre = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                retriever.text(MediaMetadataRetriever.METADATA_KEY_GENRE)
            } else {
                null
            }
            val year = parseYear(retriever.text(MediaMetadataRetriever.METADATA_KEY_YEAR))
                ?: parseYear(retriever.text(MediaMetadataRetriever.METADATA_KEY_DATE))
            val picture = runCatching { retriever.embeddedPicture }.getOrNull()
            AudioMetadata(
                title = title,
                artist = artist,
                album = album,
                durationMs = duration,
                artwork = picture?.takeIf { it.isNotEmpty() },
                bitrateBps = bitrate.coerceAtLeast(0),
                genre = genre,
                year = year
            )
        } catch (error: Exception) {
            Log.w(TAG, "Could not read metadata from $label (${error.javaClass.simpleName})")
            AudioMetadata(
                title = fallbackTitle,
                artist = fallbackArtist,
                album = fallbackAlbum,
                durationMs = 0,
                artwork = null,
                bitrateBps = 0
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun MediaMetadataRetriever.text(key: Int): String? =
        extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }

    private fun parseYear(value: String?): Int? {
        val match = Regex("\\b(\\d{4})\\b").find(value ?: return null) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 1000..2100 }
    }

    fun isValidImage(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) {
            return false
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return options.outWidth > 0 && options.outHeight > 0
    }
}
