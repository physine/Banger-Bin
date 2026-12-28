package org.schabi.newpipe.music.download

import java.util.Locale

/** Keys used for the per-playlist and per-channel rules stored in preferences. */
object DownloadRuleKeys {

    fun playlist(playlistId: Long): String = "playlist:$playlistId"

    fun playlistName(name: String): String = "playlist_name:${normalizeName(name)}"

    fun channel(name: String): String = "channel:${normalizeName(name)}"

    fun normalizeName(name: String): String =
        name.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}

/**
 * Picks the most specific download template for a track:
 * playlist id rule, then playlist name rule, then channel rule, then the global audio template.
 * Blank rules are ignored so clearing a rule falls through to the next level.
 */
object DownloadRuleResolver {

    fun resolve(
        defaultTemplate: String,
        rules: Map<String, String>,
        playlistId: Long?,
        playlistName: String?,
        channelName: String?
    ): String {
        val keys = buildList {
            playlistId?.let { add(DownloadRuleKeys.playlist(it)) }
            playlistName?.takeIf { it.isNotBlank() }
                ?.let { add(DownloadRuleKeys.playlistName(it)) }
            channelName?.takeIf { it.isNotBlank() }
                ?.let { add(DownloadRuleKeys.channel(it)) }
        }
        for (key in keys) {
            val rule = rules[key]?.trim()
            if (!rule.isNullOrEmpty() && DownloadPathTemplate.validate(rule) == null) {
                return rule
            }
        }
        val fallback = defaultTemplate.trim()
        return if (DownloadPathTemplate.validate(fallback) == null) {
            fallback
        } else {
            DownloadPathTemplate.DEFAULT_AUDIO
        }
    }
}
