package org.schabi.newpipe.music.quality

import java.util.Locale

/**
 * Where an audio stream comes from. The order of [defaultPriority] is the suggested preference
 * order for this personal build: owned/local lossless first, then purchased lossless, then the
 * streaming services in descending practical quality. It is deliberately data, not a ranking of
 * platforms: users can reorder it in settings and a per-track/playlist override can move one
 * source to the front of the search.
 */
enum class PlaybackSource(val key: String, val folderName: String) {
    LOCAL("local", "Local"),
    BANDCAMP("bandcamp", "Bandcamp"),
    SOUNDCLOUD("soundcloud", "SoundCloud"),
    DEEZER("deezer", "Deezer"),
    YOUTUBE("youtube", "YouTube"),
    BILIBILI("bilibili", "BiliBili"),
    NICONICO("niconico", "Niconico"),
    PEERTUBE("peertube", "PeerTube"),
    MEDIA_CCC("media_ccc", "media.ccc.de"),
    OTHER("other", "Online");

    companion object {
        val defaultPriority: List<PlaybackSource> = listOf(
            LOCAL,
            BANDCAMP,
            SOUNDCLOUD,
            DEEZER,
            YOUTUBE,
            BILIBILI,
            NICONICO,
            PEERTUBE,
            MEDIA_CCC,
            OTHER
        )

        fun fromKey(key: String?): PlaybackSource? =
            entries.firstOrNull { it.key == key?.trim()?.lowercase(Locale.ROOT) }
    }
}
