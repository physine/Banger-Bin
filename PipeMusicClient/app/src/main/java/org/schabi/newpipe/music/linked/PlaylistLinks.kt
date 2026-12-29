package org.schabi.newpipe.music.linked

import java.util.Locale

/**
 * Link helpers for playlists pasted into the search field. YouTube playlist identity is the
 * `list` query parameter, so share links with extra tracking parameters still map to one local
 * playlist. Other services fall back to the exact normalized URL.
 */
object PlaylistLinks {

    /** ServiceList.YouTube.serviceId; kept here so this parser stays free of extractor setup. */
    const val YOUTUBE_SERVICE_ID = 0

    private val listParameter = Regex("[?&]list=([A-Za-z0-9_-]+)")
    private val webHosts = listOf(
        "www.",
        "youtu.be/",
        "youtube.com/",
        "music.youtube.com/",
        "m.youtube.com/",
        "soundcloud.com/",
        "bandcamp.com/",
        "bilibili.com/",
        "nicovideo.jp/",
        "peertube."
    )

    fun youtubeListId(url: String?): String? =
        url?.let { listParameter.find(it)?.groupValues?.getOrNull(1) }

    /** Stable database identity for a linked remote playlist. */
    fun canonicalKey(serviceId: Int, url: String): String {
        val trimmed = url.trim()
        val listId = youtubeListId(trimmed)
        return if (serviceId == YOUTUBE_SERVICE_ID && listId != null) {
            "youtube:playlist:$listId"
        } else {
            "service:$serviceId:$trimmed"
        }
    }

    /** URL stored for later refreshes; strips YouTube tracking parameters. */
    fun canonicalUrl(serviceId: Int, url: String): String {
        val trimmed = url.trim()
        val listId = youtubeListId(trimmed)
        if (serviceId == YOUTUBE_SERVICE_ID && listId != null) {
            return "https://www.youtube.com/playlist?list=$listId"
        }
        return if (isLink(trimmed)) normalizeLink(trimmed) else trimmed
    }

    fun isLink(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return false
        }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return true
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        return webHosts.any { lower.startsWith(it) }
    }

    /** Accepts pasted links without a scheme by defaulting to https. */
    fun normalizeLink(text: String): String {
        val trimmed = text.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }
}
