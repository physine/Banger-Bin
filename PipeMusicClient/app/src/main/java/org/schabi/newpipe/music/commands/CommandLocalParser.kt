package org.schabi.newpipe.music.commands

import org.schabi.newpipe.music.enrichment.DeepSeekTaxonomy
import java.util.Locale

/**
 * Offline, deterministic fast path for common Banger Bin commands. It never touches Room or the
 * network, so play/pause/volume/sleep, simple play/search/bin/download/like commands and the common
 * playlist/mix phrasings work without an API key. Anything not matched returns null so the
 * DeepSeek planner (when configured) can handle the long tail.
 */
class CommandLocalParser {

    fun parse(raw: String): CommandParseOutcome.Plan? {
        val original = raw.trim()
        if (original.isEmpty()) {
            return null
        }
        val normalized = normalize(original)
        if (normalized.isEmpty()) {
            return null
        }
        val lower = normalized.lowercase(Locale.ROOT)
        val plan = parseSleepTimer(lower, original)
            ?: parseVolume(lower, original)
            ?: parsePlaybackControl(lower, original)
            ?: parseLike(lower, original)
            ?: parseAlbumCommands(normalized, original)
            ?: parseBinOrDownload(normalized, lower, original)
            ?: parseRadio(normalized, lower, original)
            ?: parsePlaylistCrud(normalized, lower, original)
            ?: parseFilterLibrary(lower, original)
            ?: parseTag(normalized, lower, original)
            ?: parseSongCrud(normalized, lower, original)
            ?: parseCreatePlaylist(normalized, lower, original)
            ?: parseMix(normalized, lower, original)
            ?: parseQueue(normalized, lower, original)
            ?: parseShuffleOrRepeat(lower, original)
            ?: parsePlay(normalized, lower, original)
            ?: parseSearch(normalized, lower, original)
        return plan?.let { CommandParseOutcome.Plan(it, CommandSource.LOCAL) }
    }

    /** Version tags the raw command explicitly excludes ("no slowed", "without reverb"). */
    fun exclusionTags(raw: String): List<String> =
        extractExclusions(normalize(raw)).tags

    fun excludesRepeats(raw: String): Boolean =
        extractExclusions(normalize(raw)).repeats

    fun era(raw: String): String? =
        extractEra(normalize(raw).lowercase(Locale.ROOT))

    fun playsAfterCreate(raw: String): Boolean =
        parsePlayAfterCreate(normalize(raw)).second

    private fun parseSleepTimer(lower: String, raw: String): CommandPlan? {
        if (!lower.contains("sleep")) {
            return null
        }
        if (Regex("(?i)^sleep\\s+(?:now|off|stop|cancel)$").matches(lower)) {
            return plan(CommandIntent.SLEEP_TIMER, CommandParams(durationMinutes = 0), raw)
        }
        val cancel = Regex("\\b(cancel|clear|stop|turn off|remove)\\b.*\\bsleep").containsMatchIn(lower) ||
            Regex("\\bsleep (timer )?(off|cancel)\\b").containsMatchIn(lower)
        if (cancel) {
            return plan(CommandIntent.SLEEP_TIMER, CommandParams(durationMinutes = 0), raw)
        }
        val minutes = extractDurationMinutes(lower) ?: return null
        return plan(CommandIntent.SLEEP_TIMER, CommandParams(durationMinutes = minutes), raw)
    }

    private fun parseVolume(lower: String, raw: String): CommandPlan? {
        if (Regex("\\bunmute\\b").containsMatchIn(lower)) {
            return plan(CommandIntent.MUTE, CommandParams(query = "off"), raw)
        }
        if (Regex("\\bmute\\b").containsMatchIn(lower)) {
            return plan(CommandIntent.MUTE, CommandParams(query = "on"), raw)
        }
        val percent = Regex("(?i)\\b(?:volume|sound)\\s*(?:to|=|at)?\\s*(\\d{1,3})\\s*%?")
            .find(lower)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("(?i)\\b(?:set|turn)\\s+(?:the\\s+)?volume\\s+(?:to|at)?\\s*(\\d{1,3})\\s*%?")
                .find(lower)?.groupValues?.get(1)?.toIntOrNull()
        if (percent != null) {
            return plan(
                CommandIntent.VOLUME,
                CommandParams(volumePercent = percent.coerceIn(0, 100)),
                raw
            )
        }
        if (Regex("(?i)\\b(?:volume\\s+up|turn\\s+(?:it\\s+)?up|louder|increase\\s+volume)\\b")
                .containsMatchIn(lower)
        ) {
            return plan(CommandIntent.VOLUME, CommandParams(query = "up"), raw)
        }
        if (Regex("(?i)\\b(?:volume\\s+down|turn\\s+(?:it\\s+)?down|quieter|decrease\\s+volume)\\b")
                .containsMatchIn(lower)
        ) {
            return plan(CommandIntent.VOLUME, CommandParams(query = "down"), raw)
        }
        return null
    }

    private fun parsePlaybackControl(lower: String, raw: String): CommandPlan? = when {
        Regex("^pause( playback| music| song| this)?$").matches(lower) ->
            plan(CommandIntent.PAUSE, CommandParams(), raw)
        Regex("^(resume|continue|unpause)( playback| music| song| this)?$").matches(lower) ->
            plan(CommandIntent.RESUME, CommandParams(), raw)
        Regex("^(next|skip|next song|skip song|skip this)$").matches(lower) ->
            plan(CommandIntent.NEXT, CommandParams(), raw)
        Regex("^(previous|prev|previous song|last song|go back)$").matches(lower) ->
            plan(CommandIntent.PREVIOUS, CommandParams(), raw)
        Regex("^(stop|stop playback|stop music)$").matches(lower) ->
            plan(CommandIntent.STOP, CommandParams(), raw)
        Regex("^(?:clear|empty)(?:\\s+the)?\\s+(?:queue|play queue|playback queue)$")
            .matches(lower) ->
            plan(CommandIntent.CLEAR_QUEUE, CommandParams(), raw, requiresConfirmation = true)
        else -> null
    }

    private fun parseLike(lower: String, raw: String): CommandPlan? = when {
        Regex("^like( this| this song| current| current track| it)?$").matches(lower) ->
            plan(CommandIntent.LIKE, CommandParams(query = "current"), raw)
        Regex("^unlike( this| this song| current| current track| it)?$").matches(lower) ->
            plan(CommandIntent.UNLIKE, CommandParams(query = "current"), raw)
        else -> null
    }

    private fun parseAlbumCommands(
        normalized: String,
        raw: String
    ): CommandPlan? {
        val listPatterns = listOf(
            Regex("(?i)^(?:show|list|display|find|give)(?:\\s+me)?(?:\\s+(?:a\\s+list\\s+of|all|the))?\\s+albums?\\s+(?:from|by)\\s+(.+)$"),
            Regex("(?i)^(?:show|list|display|find|give)(?:\\s+me)?(?:\\s+(?:all|the))?\\s+(.+?)'s\\s+albums?$"),
            Regex("(?i)^(?:what|which)\\s+albums?\\s+(?:does|do|has|have)\\s+(.+?)(?:\\s+(?:have|released|made|got))?$"),
            Regex("(?i)^albums?\\s+(?:from|by)\\s+(.+)$")
        )
        for (regex in listPatterns) {
            val match = regex.find(normalized) ?: continue
            val artist = albumArtist(match.groupValues[1])
            if (artist.isNotBlank()) {
                return plan(CommandIntent.LIST_ALBUMS, CommandParams(artist = artist), raw)
            }
        }
        Regex("(?i)^(?:show|list|display|find|give)(?:\\s+me)?\\s+(.+?)\\s+albums?$")
            .find(normalized)?.let { match ->
                val artist = albumArtist(match.groupValues[1])
                if (artist.isNotBlank() &&
                    !artist.equals("all", ignoreCase = true) &&
                    !artist.equals("my", ignoreCase = true)
                ) {
                    return plan(CommandIntent.LIST_ALBUMS, CommandParams(artist = artist), raw)
                }
            }

        val listMode = listOf(
            Regex("(?i)^(?:download|grab|get|save)\\s+(.+?)'s\\s+(?:all\\s+)?albums?$"),
            Regex("(?i)^(?:download|grab|get|save)\\s+(?:all\\s+)?albums?\\s+(?:from|by)\\s+(.+)$")
        )
        for (regex in listMode) {
            val match = regex.find(normalized) ?: continue
            val artist = albumArtist(match.groupValues[1])
            if (artist.isNotBlank()) {
                return plan(
                    CommandIntent.DOWNLOAD_ALBUM,
                    CommandParams(artist = artist),
                    raw
                )
            }
        }

        val named = listOf(
            Regex("(?i)^(?:download|grab|get|save)\\s+(.+?)'s\\s+(.+?)\\s+albums$") to true,
            Regex("(?i)^(?:download|grab|get|save)\\s+(.+?)'s\\s+album\\s+(.+)$") to false,
            Regex("(?i)^(?:download|grab|get|save)\\s+(.+?)'s\\s+(.+?)\\s+album$") to false,
            Regex("(?i)^(?:download|grab|get|save)\\s+(?:the\\s+)?albums\\s+(.+?)\\s+by\\s+(.+)$") to true,
            Regex("(?i)^(?:download|grab|get|save)\\s+(?:the\\s+)?album\\s+(.+?)\\s+by\\s+(.+)$") to false
        )
        for ((regex, splitNames) in named) {
            val match = regex.find(normalized) ?: continue
            val possessive = regex.pattern.contains("'s")
            val artist = albumArtist(
                if (possessive) match.groupValues[1] else match.groupValues[2]
            )
            val names = parseAlbumNames(
                if (possessive) match.groupValues[2] else match.groupValues[1],
                split = splitNames
            )
            if (artist.isNotBlank() && names.isNotEmpty()) {
                return plan(
                    CommandIntent.DOWNLOAD_ALBUM,
                    CommandParams(artist = artist, albums = names),
                    raw
                )
            }
            if (artist.isNotBlank()) {
                return plan(
                    CommandIntent.DOWNLOAD_ALBUM,
                    CommandParams(artist = artist),
                    raw
                )
            }
        }
        return null
    }

    private fun albumArtist(value: String): String =
        cleanTarget(value)
            .removeSuffix("'s")
            .replace(Regex("(?i)^\\s*all\\s+"), "")
            .trim()

    private fun parseAlbumNames(value: String, split: Boolean): List<String> {
        val cleaned = cleanTarget(value)
            .replace(Regex("(?i)\\s+albums?$"), "")
            .trim()
        if (cleaned.equals("all", ignoreCase = true)) {
            return emptyList()
        }
        if (!split) {
            return listOf(cleaned).filter { it.isNotBlank() }
        }
        return cleaned.split(Regex("(?i)\\s*,\\s*|\\s+and\\s+"))
            .map { part -> cleanTarget(part.replace(Regex("(?i)\\s+albums?$"), "")) }
            .filter { it.isNotBlank() }
    }

    private fun parseBinOrDownload(
        normalized: String,
        lower: String,
        raw: String
    ): CommandPlan? {
        val binWithDownload = Regex(
            "(?i)^bin\\s+(?:this|current|the current track|the current song|it)" +
                "(?:\\s+and|,|\\s+then)?\\s+download\\s+(?:the\\s+)?(flac|lossless)\\b"
        ).containsMatchIn(lower)
        if (binWithDownload) {
            return plan(
                CommandIntent.BIN_TRACK,
                CommandParams(query = "current", lossless = true),
                raw,
                requiresConfirmation = true
            )
        }
        val bin = Regex(
            "(?i)^bin\\s+(this|current|the current track|the current song|it)(?:\\s+please)?$"
        ).matches(lower)
        if (bin) {
            return plan(
                CommandIntent.BIN_TRACK,
                CommandParams(query = "current"),
                raw,
                requiresConfirmation = true
            )
        }
        Regex("(?i)^bin\\s+(.+)$").find(normalized)?.let { match ->
            return plan(
                CommandIntent.BIN_TRACK,
                CommandParams(query = cleanTarget(match.groupValues[1]), lossless = false),
                raw,
                requiresConfirmation = true
            )
        }
        if (Regex("(?i)^(?:upgrade|convert)\\s+(?:this|current|it)?.*\\b(?:to\\s+)?(?:flac|lossless)\\b")
                .containsMatchIn(lower)
        ) {
            return plan(
                CommandIntent.DOWNLOAD,
                CommandParams(query = "current", lossless = true),
                raw,
                requiresConfirmation = true
            )
        }
        if (Regex("(?i)^download\\s+(?:the\\s+)?(flac|lossless)\\b").containsMatchIn(lower)) {
            return plan(
                CommandIntent.DOWNLOAD,
                CommandParams(query = "current", lossless = true),
                raw,
                requiresConfirmation = true
            )
        }
        if (Regex("(?i)^download\\s+(this|current|the current track|the current song|it)$")
                .matches(lower)
        ) {
            return plan(
                CommandIntent.DOWNLOAD,
                CommandParams(query = "current"),
                raw
            )
        }
        Regex("(?i)^download\\s+(.+)$").find(normalized)?.let { match ->
            var target = cleanTarget(match.groupValues[1])
            val lossless = Regex("(?i)\\b(?:flac|lossless)\\b").containsMatchIn(target)
            target = target.replace(Regex("(?i)\\b(?:in\\s+|as\\s+)?(?:flac|lossless)\\b"), "")
                .replace(Regex("\\s+"), " ").trim()
            val source = extractSource(target)
            target = removeSourcePhrase(target)
            val playlistMatch = Regex("(?i)^playlist\\s+(.+)$").find(target)
            if (playlistMatch != null) {
                return plan(
                    CommandIntent.DOWNLOAD,
                    CommandParams(
                        playlistName = playlistMatch.groupValues[1].trim().trim('"'),
                        lossless = lossless,
                        source = source
                    ),
                    raw,
                    requiresConfirmation = true
                )
            }
            return plan(
                CommandIntent.DOWNLOAD,
                CommandParams(
                    query = target.ifBlank { null },
                    lossless = lossless,
                    source = source
                ),
                raw,
                requiresConfirmation = lossless
            )
        }
        return null
    }

    private fun parseRadio(normalized: String, lower: String, raw: String): CommandPlan? {
        if (!Regex("(?i)\\bradio\\b").containsMatchIn(lower)) {
            return null
        }
        val thisTrack = Regex(
            "(?i)(?:radio|start radio)\\s+(?:from\\s+)?(?:this|the current|current)(?:\\s+(?:song|track))?"
        ).containsMatchIn(lower) ||
            Regex("(?i)(?:from|using)\\s+this\\s+(?:song|track)\\s+radio").containsMatchIn(lower) ||
            Regex("(?i)^radio\\s+(?:this|current)(?:\\s+(?:song|track))?$").matches(lower)
        if (thisTrack) {
            return plan(CommandIntent.RADIO, CommandParams(query = "current"), raw)
        }
        Regex("(?i)^(?:start\\s+)?radio\\s+(?:from|using|based on)\\s+(.+)$")
            .find(normalized)?.let { match ->
                return plan(
                    CommandIntent.RADIO,
                    CommandParams(query = cleanTarget(match.groupValues[1])),
                    raw
                )
            }
        return null
    }

    private fun parseFilterLibrary(lower: String, raw: String): CommandPlan? {
        val hasFilterVerb = Regex("(?i)\\b(show|filter|display|find)\\b")
            .containsMatchIn(lower)
        val lossless = Regex("(?i)\\b(flac|lossless|wav|alac)\\b").containsMatchIn(lower)
        val missingGenre = lower.contains("missing genre")
        val liked = Regex("(?i)\\b(liked|favorite|favourite)s?\\b").containsMatchIn(lower)
        val downloaded = Regex("(?i)\\bdownloaded\\s+(?:last|this|today|yesterday|in\\s+the\\s+last)\\b")
            .containsMatchIn(lower)
        val notPlayed = Regex("(?i)\\bartists?\\b.*\\b(?:not played|haven't played|havent played)\\b")
            .containsMatchIn(lower)
        val looksLikeFilter = (hasFilterVerb && (lossless || missingGenre || liked ||
            lower.contains("downloaded") || notPlayed)) ||
            missingGenre || downloaded || notPlayed ||
            Regex("(?i)^(?:only\\s+)?(?:flac|lossless)(?:\\s+tracks?)?$").matches(lower)
        if (!looksLikeFilter) {
            return null
        }
        val query = when {
            Regex("(?i)\\b(flac|lossless|wav|alac)\\b").containsMatchIn(lower) -> "lossless"
            lower.contains("missing genre") -> "missing genre"
            Regex("(?i)\\b(liked|favorite|favourite)s?\\b").containsMatchIn(lower) -> "liked"
            Regex("(?i)(not played|haven't played|havent played)").containsMatchIn(lower) -> {
                val days = extractRelativeDays(lower) ?: 90
                "artists not played $days days"
            }
            lower.contains("downloaded") -> {
                val days = extractRelativeDays(lower) ?: 7
                "downloaded $days days"
            }
            else -> null
        } ?: return null
        return plan(
            CommandIntent.FILTER_LIBRARY,
            CommandParams(query = query, rawCommand = raw),
            raw
        )
    }

    private fun parseTag(normalized: String, lower: String, raw: String): CommandPlan? {
        val genrePatterns = listOf(
            Regex("(?i)^set\\s+(?:the\\s+)?genre\\s+of\\s+(?:this|the current|current)\\s+(?:track|song)\\s+to\\s+(.+)$"),
            Regex("(?i)^set\\s+(?:this|the current|current)\\s+(?:track|song)'s?\\s+genre\\s+to\\s+(.+)$"),
            Regex("(?i)^change\\s+(?:the\\s+)?genre\\s+of\\s+(?:this|the current|current)\\s+(?:track|song)\\s+to\\s+(.+)$")
        )
        genrePatterns.forEach { pattern ->
            pattern.find(normalized)?.let { match ->
                val genre = match.groupValues[1].trim().trimEnd('.', '!')
                if (genre.isNotEmpty()) {
                    return plan(
                        CommandIntent.TAG,
                        CommandParams(
                            genre = DeepSeekTaxonomy.canonicalGenre(genre) ?: genre,
                            query = "current"
                        ),
                        raw
                    )
                }
            }
        }
        val versionPatterns = listOf(
            Regex("(?i)^(?:mark|set)\\s+(?:the\\s+)?version(?:\\s+of\\s+(?:this|the current|current)\\s+(?:track|song))?\\s+(?:as|to)\\s+(.+)$"),
            Regex("(?i)^(?:add|set)\\s+(?:the\\s+)?(.+?)\\s+(?:tag|version)\\s+(?:to|on)\\s+(?:this|the current|current)\\s+(?:track|song)$"),
            Regex("(?i)^(?:mark|tag)\\s+(?:this|the current|current)\\s+(?:track|song)\\s+as\\s+(.+)$")
        )
        versionPatterns.forEach { pattern ->
            pattern.find(normalized)?.let { match ->
                val tags = canonicalTagsAnywhere(match.groupValues[1])
                if (tags.isNotEmpty()) {
                    return plan(
                        CommandIntent.TAG,
                        CommandParams(versionTags = tags, query = "current"),
                        raw
                    )
                }
            }
        }
        return null
    }

    private fun parsePlaylistCrud(
        normalized: String,
        lower: String,
        raw: String
    ): CommandPlan? {
        Regex("(?i)^(?:open|show|display|view)\\s+(?:my\\s+|the\\s+)?playlist\\s+(.+)$")
            .find(normalized)?.let { match ->
                val name = cleanTarget(match.groupValues[1])
                if (name.isNotBlank()) {
                    return plan(
                        CommandIntent.OPEN_PLAYLIST,
                        CommandParams(playlistName = name, rawCommand = raw),
                        raw
                    )
                }
            }
        Regex(
            "(?i)^(?:rename|change\\s+(?:the\\s+)?name\\s+of)\\s+(?:the\\s+)?playlist\\s+" +
                "(.+?)\\s+to\\s+(.+)$"
        ).find(normalized)?.let { match ->
            val name = cleanTarget(match.groupValues[1])
            val newName = cleanTarget(match.groupValues[2])
            if (name.isNotBlank() && newName.isNotBlank()) {
                return plan(
                    CommandIntent.RENAME_PLAYLIST,
                    CommandParams(playlistName = name, newName = newName, rawCommand = raw),
                    raw
                )
            }
        }
        Regex("(?i)^(?:delete|remove|destroy)\\s+(?:the\\s+)?playlist\\s+(.+)$")
            .find(normalized)?.let { match ->
                val name = cleanTarget(match.groupValues[1])
                if (name.isNotBlank()) {
                    return plan(
                        CommandIntent.DELETE_PLAYLIST,
                        CommandParams(playlistName = name, rawCommand = raw),
                        raw
                    )
                }
            }
        Regex("(?i)^(?:add|put)\\s+(.+?)\\s+(?:to|into|on)\\s+(?:the\\s+)?playlist\\s+(.+)$")
            .find(normalized)?.let { match ->
                val trackQuery = cleanTrackQuery(match.groupValues[1])
                val playlist = cleanTarget(match.groupValues[2])
                if (trackQuery.isNotBlank() && playlist.isNotBlank() &&
                    !isComplexCollectionTarget(trackQuery)
                ) {
                    return plan(
                        CommandIntent.ADD_TO_PLAYLIST,
                        CommandParams(
                            playlistName = playlist,
                            query = trackQuery,
                            rawCommand = raw
                        ),
                        raw
                    )
                }
            }
        Regex("(?i)^(?:remove|take)\\s+(.+?)\\s+from\\s+(?:the\\s+)?playlist\\s+(.+)$")
            .find(normalized)?.let { match ->
                val trackQuery = cleanTrackQuery(match.groupValues[1])
                val playlist = cleanTarget(match.groupValues[2])
                if (trackQuery.isNotBlank() && playlist.isNotBlank() &&
                    !isComplexCollectionTarget(trackQuery)
                ) {
                    return plan(
                        CommandIntent.REMOVE_FROM_PLAYLIST,
                        CommandParams(
                            playlistName = playlist,
                            query = trackQuery,
                            rawCommand = raw
                        ),
                        raw
                    )
                }
            }
        return null
    }

    private fun parseSongCrud(
        normalized: String,
        lower: String,
        raw: String
    ): CommandPlan? {
        Regex("(?i)^(?:add|import|put|save)\\s+(.+?)\\s+(?:to|into|in)\\s+(?:my\\s+)?library$")
            .find(normalized)?.let { match ->
                val target = cleanTrackQuery(match.groupValues[1])
                if (target.isNotBlank() && !isComplexCollectionTarget(target)) {
                    return plan(
                        CommandIntent.ADD_TRACK,
                        CommandParams(query = target, rawCommand = raw),
                        raw
                    )
                }
            }
        Regex("(?i)^(?:delete|remove|erase)\\s+(?:this|current)(?:\\s+(?:song|track))?$")
            .find(normalized)?.let {
                return plan(
                    CommandIntent.DELETE_TRACK,
                    CommandParams(query = "current", rawCommand = raw),
                    raw
                )
            }
        Regex("(?i)^(?:delete|remove|erase)\\s+(?:the\\s+)?(?:song|track)\\s+(.+)$")
            .find(normalized)?.let { match ->
                val target = cleanTrackQuery(match.groupValues[1])
                if (target.isNotBlank() && !isComplexCollectionTarget(target)) {
                    return plan(
                        CommandIntent.DELETE_TRACK,
                        CommandParams(query = target, rawCommand = raw),
                        raw
                    )
                }
            }
        Regex("(?i)^rename\\s+(?:the\\s+)?(?:song|track)\\s+(.+?)\\s+to\\s+(.+)$")
            .find(normalized)?.let { match ->
                return editTrackPlan(
                    target = match.groupValues[1],
                    field = "title",
                    value = match.groupValues[2],
                    raw = raw
                )
            }
        listOf("title", "artist", "album", "genre").forEach { field ->
            val explicit = Regex(
                "(?i)^(?:set|change|update|edit)\\s+(?:the\\s+)?$field\\s+(?:of|for)\\s+" +
                    "(?:the\\s+)?(?:song|track)\\s+(.+?)\\s+to\\s+(.+)$"
            ).find(normalized)
            if (explicit != null) {
                return editTrackPlan(
                    target = explicit.groupValues[1],
                    field = field,
                    value = explicit.groupValues[2],
                    raw = raw
                )
            }
            val current = Regex(
                "(?i)^(?:set|change|update|edit)\\s+(?:the\\s+)?$field\\s+(?:of|for)\\s+" +
                    "(this|current)(?:\\s+(?:song|track))?\\s+to\\s+(.+)$"
            ).find(normalized)
            if (current != null) {
                return editTrackPlan(
                    target = current.groupValues[1],
                    field = field,
                    value = current.groupValues[2],
                    raw = raw
                )
            }
            val generic = Regex(
                "(?i)^(?:set|change|update|edit)\\s+(?:the\\s+)?$field\\s+(?:of|for)\\s+" +
                    "(.+?)\\s+to\\s+(.+)$"
            ).find(normalized)
            if (generic != null && !generic.groupValues[1].contains("playlist", true)) {
                return editTrackPlan(
                    target = generic.groupValues[1],
                    field = field,
                    value = generic.groupValues[2],
                    raw = raw
                )
            }
        }
        Regex("(?i)^(?:like|favorite|favourite)\\s+(.+)$")
            .find(normalized)?.let { match ->
                val target = cleanTrackQuery(match.groupValues[1])
                if (target.isNotBlank() && !isComplexCollectionTarget(target)) {
                    return plan(
                        CommandIntent.EDIT_TRACK,
                        CommandParams(
                            query = target,
                            newFavorite = true,
                            rawCommand = raw
                        ),
                        raw
                    )
                }
            }
        Regex("(?i)^(?:unlike|unfavorite|unfavourite)\\s+(.+)$")
            .find(normalized)?.let { match ->
                val target = cleanTrackQuery(match.groupValues[1])
                if (target.isNotBlank() && !isComplexCollectionTarget(target)) {
                    return plan(
                        CommandIntent.EDIT_TRACK,
                        CommandParams(
                            query = target,
                            newFavorite = false,
                            rawCommand = raw
                        ),
                        raw
                    )
                }
            }
        return null
    }

    private fun editTrackPlan(
        target: String,
        field: String,
        value: String,
        raw: String
    ): CommandPlan? {
        val resolvedTarget = if (
            Regex("(?i)^(?:this|current)(?:\\s+(?:song|track))?$").matches(target.trim())
        ) {
            "current"
        } else {
            cleanTrackQuery(target)
        }
        val newValue = cleanTarget(value).trim()
        if (resolvedTarget.isBlank() || newValue.isBlank()) {
            return null
        }
        val base = CommandParams(query = resolvedTarget, rawCommand = raw)
        val params = when (field) {
            "title" -> base.copy(newTitle = newValue)
            "artist" -> base.copy(newArtist = newValue)
            "album" -> base.copy(newAlbum = newValue)
            "genre" -> base.copy(newGenre = newValue)
            else -> base
        }
        return plan(CommandIntent.EDIT_TRACK, params, raw)
    }

    private fun cleanTrackQuery(value: String): String = cleanTarget(value)
        .replace(Regex("(?i)^(?:the\\s+)?(?:song|track|tune)\\s+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun isComplexCollectionTarget(query: String): Boolean {
        val lower = query.lowercase(Locale.ROOT)
        return lower.startsWith("all ") ||
            lower.startsWith("every ") ||
            Regex("\\b(?:songs|tracks)\\s*$").containsMatchIn(lower) ||
            Regex("\\b(?:songs?|tracks?)\\s+by\\b").containsMatchIn(lower)
    }

    private fun parsePlayAfterCreate(text: String): Pair<String, Boolean> {
        val regex = Regex(
            "(?i)\\s*(?:,|\\band\\b|\\bthen\\b)\\s*(?:start\\s+)?play(?:ing)?" +
                "(?:\\s+(?:it|the\\s+playlist|the\\s+mix|them))?\\s*$"
        )
        val match = regex.find(text) ?: return text.trim() to false
        return text.substring(0, match.range.first).trim() to true
    }

    private fun parseCreatePlaylist(
        normalized: String,
        lower: String,
        raw: String
    ): CommandPlan? {
        if (!Regex("(?i)^(?:create|make|build|generate)\\b").containsMatchIn(lower)) {
            return null
        }
        if (!Regex("(?i)\\bplaylist\\b").containsMatchIn(lower)) {
            return null
        }
        val exclusions = extractExclusions(normalized)
        val (cleaned, playAfterCreate) = parsePlayAfterCreate(exclusions.cleaned)
        val cleanedLower = cleaned.lowercase(Locale.ROOT)
        val era = extractEra(cleanedLower)
        val cleanedNoEra = removeEra(cleaned)
        val cleanedLowerNoEra = cleanedNoEra.lowercase(Locale.ROOT)
        val requestedTags = canonicalTagsAnywhere(cleanedLower)
        val count = extractTrackCount(cleanedLower)
        val playlistName = extractPlaylistName(cleaned)
        val source = extractSource(cleanedLower)
        val artistTop = Regex(
            "(?i)^(?:create|make|build|generate)\\s+(?:a\\s+|an\\s+|me\\s+)?playlist\\s+" +
                "(?:of\\s+|from\\s+|with\\s+|for\\s+)?(.+?)\\s+top\\s+songs?\\b"
        ).find(cleanedNoEra)
            ?: Regex(
                "(?i)^(?:create|make|build|generate)\\s+(?:a\\s+|an\\s+|me\\s+)?playlist\\s+" +
                    "(?:of\\s+|from\\s+|with\\s+|for\\s+)?top\\s+songs?\\s+(?:by|from)\\s+(.+)$"
            ).find(cleanedNoEra)
        if (artistTop != null) {
            val artist = cleanArtistName(artistTop.groupValues[1])
            if (artist.isNotBlank()) {
                return plan(
                    CommandIntent.CREATE_PLAYLIST,
                    CommandParams(
                        playlistName = playlistName,
                        artist = artist,
                        sort = "TOP",
                        trackCount = count ?: 20,
                        versionTags = requestedTags,
                        excludeVersionTags = exclusions.tags,
                        excludeRepeats = exclusions.repeats,
                        source = source,
                        era = era,
                        playAfterCreate = playAfterCreate,
                        rawCommand = raw
                    ),
                    raw,
                    requiresConfirmation = true
                )
            }
        }
        val sort = when {
            Regex("(?i)\\b(liked|favorite|favourite)s?\\b")
                .containsMatchIn(cleanedLowerNoEra) -> "LIKED"
            Regex("(?i)\\b(most played|top played|most listened|top songs|favorites?)\\b")
                .containsMatchIn(cleanedLowerNoEra) -> "TOP"
            Regex("(?i)\\b(recently added|recent|newest)\\b")
                .containsMatchIn(cleanedLowerNoEra) -> "RECENT"
            else -> null
        }
        val genre = genreInText(cleanedLowerNoEra)
        val specialQuery = when {
            Regex("(?i)\\bcurrent queue\\b|\\bplay queue\\b")
                .containsMatchIn(cleanedLowerNoEra) -> "current queue"
            Regex("(?i)\\bcurrent track\\b.*\\bradio\\b")
                .containsMatchIn(cleanedLowerNoEra) -> "radio"
            else -> null
        }
        if (sort == null && genre == null && specialQuery == null && era == null) {
            return null
        }
        return plan(
            CommandIntent.CREATE_PLAYLIST,
            CommandParams(
                playlistName = playlistName,
                genre = genre,
                sort = sort,
                trackCount = count ?: 0,
                query = specialQuery,
                versionTags = requestedTags,
                excludeVersionTags = exclusions.tags,
                excludeRepeats = exclusions.repeats,
                source = source,
                era = era,
                playAfterCreate = playAfterCreate,
                rawCommand = raw
            ),
            raw,
            requiresConfirmation = true
        )
    }

    private fun parseMix(normalized: String, lower: String, raw: String): CommandPlan? {
        if (!Regex("(?i)\\bmix\\b").containsMatchIn(lower) &&
            !Regex("(?i)^(?:make|create|build)\\b.*\\b(?:playlist|queue)\\b").containsMatchIn(lower)
        ) {
            return null
        }
        if (Regex("(?i)^(?:create|make|build|generate)\\b.*\\bplaylist\\b").containsMatchIn(lower) &&
            !Regex("(?i)\\bmix\\b").containsMatchIn(lower)
        ) {
            return null
        }
        val exclusions = extractExclusions(normalized)
        val (mixText, playAfterCreate) = parsePlayAfterCreate(exclusions.cleaned)
        val exclusionsLower = mixText.lowercase(Locale.ROOT)
        val duration = extractDurationMinutes(exclusionsLower)
        val count = extractTrackCount(exclusionsLower)
        val mood = moodInText(exclusionsLower)
        val genre = genreInText(exclusionsLower)
        val playlistName = extractPlaylistName(mixText)
        val source = extractSource(exclusionsLower)
        if (duration == null && count == null && mood == null && genre == null &&
            !Regex("(?i)\\bmix\\b").containsMatchIn(lower)
        ) {
            return null
        }
        return plan(
            CommandIntent.MIX,
            CommandParams(
                playlistName = playlistName,
                genre = genre,
                mood = mood,
                sort = "TOP",
                durationMinutes = duration ?: 0,
                trackCount = count ?: 0,
                versionTags = canonicalTagsAnywhere(exclusionsLower),
                excludeVersionTags = exclusions.tags,
                excludeRepeats = exclusions.repeats,
                source = source,
                playAfterCreate = playAfterCreate,
                rawCommand = raw
            ),
            raw,
            requiresConfirmation = true
        )
    }

    private fun parseQueue(normalized: String, lower: String, raw: String): CommandPlan? {
        val playNext = Regex("(?i)^play\\s+next\\s+(.+)$").find(normalized)
        val addToQueue = Regex(
            "(?i)^(?:add|queue)\\s+(.+?)\\s+(?:to|in|on)\\s+(?:the\\s+)?(?:queue|playlist queue)$"
        ).find(normalized)
            ?: Regex("(?i)^add\\s+(.+?)\\s+to\\s+queue$").find(normalized)
            ?: Regex("(?i)^queue\\s+(?:up\\s+)?(.+)$").find(normalized)
        val match = playNext ?: addToQueue ?: return null
        val query = cleanTarget(match.groupValues[1])
        if (query.isBlank()) {
            return null
        }
        val source = extractSource(query)
        val cleaned = removeExclusionsAndVersion(removeSourcePhrase(query))
        return plan(
            CommandIntent.QUEUE,
            CommandParams(
                query = cleaned.query.ifBlank { null },
                artist = cleaned.artist,
                title = cleaned.title,
                versionTags = cleaned.tags,
                source = source,
                queueNext = playNext != null,
                rawCommand = raw
            ),
            raw
        )
    }

    private fun parseShuffleOrRepeat(lower: String, raw: String): CommandPlan? {
        val shufflePlay = Regex("(?i)^shuffle\\s+play\\s+(.+)$").find(lower)
        if (shufflePlay != null) {
            val target = cleanTarget(shufflePlay.groupValues[1])
            val cleaned = removeExclusionsAndVersion(removeSourcePhrase(target))
            if (cleaned.query.isBlank() && cleaned.tags.isEmpty()) {
                return null
            }
            val (artist, title) = splitArtistTitle(cleaned.query)
            return plan(
                CommandIntent.PLAY,
                CommandParams(
                    query = cleaned.query.ifBlank { null },
                    artist = artist,
                    title = title,
                    versionTags = cleaned.tags,
                    shuffle = true,
                    source = extractSource(target)
                ),
                raw
            )
        }
        if (Regex("(?i)^shuffle(?:\\s+(on|off))?$").matches(lower)) {
            val mode = Regex("\\b(on|off)$").find(lower)?.groupValues?.get(1)?.lowercase()
                ?: "on"
            return plan(CommandIntent.SHUFFLE, CommandParams(query = mode), raw)
        }
        if (Regex("(?i)^repeat(?:\\s+(all|one|off|this))?$").matches(lower)) {
            val mode = Regex("\\b(all|one|off|this)$").find(lower)?.groupValues?.get(1)
                ?.uppercase(Locale.ROOT) ?: "ALL"
            return plan(CommandIntent.REPEAT, CommandParams(repeatMode = mode), raw)
        }
        return null
    }

    private fun parsePlay(normalized: String, lower: String, raw: String): CommandPlan? {
        if (!Regex("(?i)^play\\b").containsMatchIn(lower)) {
            return null
        }
        if (Regex("(?i)^play$").matches(lower)) {
            return plan(CommandIntent.PLAY, CommandParams(), raw)
        }
        var target = normalized.replaceFirst(Regex("(?i)^play\\s+"), "").trim()
        if (Regex("(?i)^(?:this|current|this song|current track|this track|it)(?:\\s+song)?$")
                .matches(target)
        ) {
            return plan(CommandIntent.PLAY, CommandParams(query = "current"), raw)
        }
        val playlistMatch = Regex("(?i)^(?:my\\s+)?playlist\\s+(.+)$").find(target)
        if (playlistMatch != null) {
            return plan(
                CommandIntent.PLAY,
                CommandParams(playlistName = cleanTarget(playlistMatch.groupValues[1])),
                raw
            )
        }
        val source = extractSource(target)
        target = removeSourcePhrase(target)
        val albumMatch = Regex("(?i)^(?:the\\s+)?album\\s+(.+)$").find(target)
        if (albumMatch != null) {
            val album = cleanTarget(albumMatch.groupValues[1])
            if (album.isNotBlank()) {
                return plan(
                    CommandIntent.PLAY,
                    CommandParams(
                        album = album,
                        query = album,
                        source = source,
                        rawCommand = raw
                    ),
                    raw
                )
            }
        }
        val cleaned = removeExclusionsAndVersion(target)
        if (cleaned.query.isBlank() && cleaned.tags.isEmpty()) {
            return null
        }
        val genre = exactGenreOf(cleaned.query)
        val (artist, title) = if (cleaned.query.isBlank()) {
            null to null
        } else {
            splitArtistTitle(cleaned.query)
        }
        return plan(
            CommandIntent.PLAY,
            CommandParams(
                artist = artist,
                title = title,
                genre = genre,
                query = cleaned.query.ifBlank { null },
                versionTags = cleaned.tags,
                source = source,
                rawCommand = raw
            ),
            raw
        )
    }

    private fun parseSearch(normalized: String, lower: String, raw: String): CommandPlan? {
        if (!Regex("(?i)^(?:search|find|look up|lookup)\\b").containsMatchIn(lower)) {
            return null
        }
        var target = normalized.replaceFirst(
            Regex("(?i)^(?:search|find|look up|lookup)\\s+"),
            ""
        ).trim()
        val source = if (Regex("(?i)^local\\b").containsMatchIn(target)) "LOCAL" else extractSource(target)
        target = target.replaceFirst(Regex("(?i)^local\\s+(?:for\\s+)?"), "")
        target = removeSourcePhrase(target)
        target = target.replaceFirst(Regex("(?i)^for\\s+"), "").trim()
        val query = cleanTarget(target)
        if (query.isBlank()) {
            return null
        }
        return plan(
            CommandIntent.SEARCH,
            CommandParams(query = query, source = source, rawCommand = raw),
            raw
        )
    }

    private fun removeExclusionsAndVersion(text: String): ParsedTarget {
        val exclusions = extractExclusions(text)
        var working = exclusions.cleaned
        val requested = LinkedHashSet<String>()
        var changed = true
        while (changed) {
            changed = false
            for ((phrase, canonical) in TRAILING_TAG_PATTERNS) {
                val regex = Regex("(?i)\\s*${Regex.escape(phrase)}\\s*$")
                if (regex.containsMatchIn(working)) {
                    requested += canonical
                    working = regex.replace(working, "").trim().trimEnd(',', '-', '/')
                    changed = true
                    break
                }
            }
        }
        val query = cleanTarget(working)
        val (artist, title) = splitArtistTitle(query)
        return ParsedTarget(
            query = query,
            artist = artist,
            title = title,
            tags = requested.toList()
        )
    }

    private fun extractExclusions(text: String): Exclusions {
        var working = text.trim()
        val tags = LinkedHashSet<String>()
        val listRegex = Regex(
            "(?i)\\b(?:no|without|exclude)\\s+(" + VERSION_TAG_ALTERNATION +
                "(?:\\s*(?:,|/|\\bor\\b|\\band\\b|\\+)\\s*" + VERSION_TAG_ALTERNATION + ")*)\\b"
        )
        listRegex.findAll(working).forEach { match ->
            tags += canonicalTagsAnywhere(match.groupValues[1])
        }
        working = listRegex.replace(working, " ")
            .replace(Regex("(?i)\\bno\\s+(?:repeats?|duplicates?)\\b"), " ")
        val repeats = Regex("(?i)\\b(?:no\\s+repeats?|no\\s+duplicates?)\\b")
            .containsMatchIn(text)
        return Exclusions(
            cleaned = working.replace(Regex("\\s+"), " ").trim().trimEnd(',', ';', ' '),
            tags = tags.toList(),
            repeats = repeats
        )
    }

    private fun canonicalTagsAnywhere(text: String): List<String> {
        val lower = text.lowercase(Locale.ROOT)
        val found = LinkedHashSet<String>()
        TAG_PATTERNS.forEach { (phrase, canonical) ->
            val regex = Regex("(?i)(?<![a-z0-9])${Regex.escape(phrase)}(?![a-z0-9])")
            if (regex.containsMatchIn(lower)) {
                found += canonical
            }
        }
        return found.toList()
    }

    private fun extractDurationMinutes(lower: String): Int? {
        Regex("(?i)\\b(?:a\\s+|an\\s+)?half\\s+hour\\b").find(lower)?.let { return 30 }
        val match = Regex(
            "(?i)\\b(\\d{1,3})\\s*(?:-\\s*)?(min|mins|minute|minutes|hr|hrs|hour|hours)\\b"
        ).find(lower) ?: return null
        val value = match.groupValues[1].toIntOrNull() ?: return null
        return if (match.groupValues[2].startsWith("h", ignoreCase = true)) value * 60 else value
    }

    private fun extractRelativeDays(lower: String): Int? {
        val match = Regex("(?i)\\b(\\d+)\\s*(day|days|week|weeks|month|months)\\b").find(lower)
            ?: return null
        val value = match.groupValues[1].toIntOrNull() ?: return null
        return when {
            match.groupValues[2].startsWith("week", ignoreCase = true) -> value * 7
            match.groupValues[2].startsWith("month", ignoreCase = true) -> value * 30
            else -> value
        }.takeIf { it > 0 }
    }

    private fun extractTrackCount(lower: String): Int? =
        Regex("(?i)\\b(\\d{1,3})\\s*(?:songs?|tracks?|tunes?)\\b").find(lower)
            ?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 500)

    private fun extractEra(lower: String): String? {
        Regex("(?i)\\b((?:19|20)\\d0)s\\b(?!\\s*(?:songs?|tracks?|tunes?)\\b)")
            .find(lower)?.let { return it.groupValues[1] + "s" }
        Regex("(?i)\\b((?:19|20)\\d{2})\\b(?!\\s*(?:songs?|tracks?|tunes?)\\b)")
            .find(lower)?.let { return it.groupValues[1] }
        Regex("(?i)\\b(\\d0)s\\b").find(lower)?.let { return it.groupValues[1] + "s" }
        return null
    }

    private fun removeEra(text: String): String = text
        .replace(
            Regex("(?i)\\b(?:19|20)\\d0s\\b(?!\\s*(?:songs?|tracks?|tunes?)\\b)"),
            " "
        )
        .replace(
            Regex("(?i)\\b(?:19|20)\\d{2}\\b(?!\\s*(?:songs?|tracks?|tunes?)\\b)"),
            " "
        )
        .replace(Regex("(?i)\\b\\d0s\\b"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun extractPlaylistName(text: String): String? {
        val match = Regex(
            "(?i)\\b(?:named|called)\\s+[\"']?(.+?)[\"']?(?=\\s+(?:from|with|using|of|for|containing)\\b|$)"
        ).find(text) ?: return null
        return match.groupValues[1].trim().trim('"', '\'').takeIf { it.isNotEmpty() }
    }

    private fun extractSource(text: String): String? =
        Regex("(?i)\\b(?:on|from|using)\\s+(youtube|soundcloud|bandcamp|local)\\b")
            .find(text)?.groupValues?.get(1)?.uppercase(Locale.ROOT)

    private fun removeSourcePhrase(text: String): String =
        text.replace(
            Regex("(?i)\\s*\\b(?:on|from|using)\\s+(?:youtube|soundcloud|bandcamp|local)\\b"),
            " "
        ).replace(Regex("\\s+"), " ").trim()

    private fun moodInText(lower: String): String? = when {
        Regex("(?i)\\b(gym|workout|exercise|cardio|run|running|lift|lifting)\\b")
            .containsMatchIn(lower) -> "gym"
        Regex("(?i)\\b(focus|study|studying|work|working|deep focus|concentrate)\\b")
            .containsMatchIn(lower) -> "focus"
        Regex("(?i)\\b(party|club|dance|dancing|pregame)\\b").containsMatchIn(lower) -> "party"
        Regex("(?i)\\b(sleep|sleeping|bedtime|calm|chill|relax)\\b").containsMatchIn(lower) -> "sleep"
        else -> null
    }

    private fun exactGenreOf(target: String): String? {
        val cleaned = target.trim()
            .removeSuffix(" music")
            .removeSuffix(" songs")
            .removeSuffix(" tracks")
            .removeSuffix(" playlist")
            .trim()
        if (cleaned.isEmpty()) {
            return null
        }
        return DeepSeekTaxonomy.canonicalGenre(cleaned)
    }

    private fun genreInText(lower: String): String? {
        val candidates = DeepSeekTaxonomy.GENRE_WHITELIST
            .map { it to it.lowercase(Locale.ROOT) }
            .sortedByDescending { it.second.length }
        candidates.forEach { (canonical, phrase) ->
            val regex = Regex("(?i)(?<![a-z0-9])${Regex.escape(phrase)}(?![a-z0-9])")
            if (regex.containsMatchIn(lower)) {
                return canonical
            }
        }
        ALIAS_GENRES.forEach { (alias, canonical) ->
            if (Regex("(?i)(?<![a-z0-9])${Regex.escape(alias)}(?![a-z0-9])")
                    .containsMatchIn(lower)
            ) {
                return canonical
            }
        }
        return null
    }

    private fun splitArtistTitle(target: String): Pair<String?, String?> {
        val parts = target.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.size >= 2 -> parts.first() to parts.drop(1).joinToString(" ")
            parts.size == 1 -> parts.first() to null
            else -> null to null
        }
    }

    private fun cleanArtistName(value: String): String =
        cleanTarget(value).removeSuffix("'s").removeSuffix("'").trim()

    private fun cleanTarget(value: String): String = value
        .trim()
        .trim('"', '\'', ',', '.', ';', ':', '!', '?')
        .replace(Regex("\\s+"), " ")

    private fun normalize(raw: String): String {
        var text = raw.trim()
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('“', '"')
            .replace('”', '"')
        text = text.replace(Regex("\\s+"), " ")
        text = text.replace(
            Regex("(?i)^(please|could you|can you|would you)\\s+"),
            ""
        )
        return text.trim().trimEnd('.', '!', '?').trim()
    }

    private fun plan(
        intent: CommandIntent,
        params: CommandParams,
        raw: String,
        requiresConfirmation: Boolean = false
    ): CommandPlan = CommandPlan(
        intent = intent,
        params = params.copy(rawCommand = raw),
        requiresConfirmation = requiresConfirmation,
        confidence = 1f
    )

    private data class Exclusions(
        val cleaned: String,
        val tags: List<String>,
        val repeats: Boolean
    )

    private data class ParsedTarget(
        val query: String,
        val artist: String?,
        val title: String?,
        val tags: List<String>
    )

    private companion object {
        val TAG_PATTERNS: List<Pair<String, String>> = listOf(
            "slowed + reverb" to "Slowed + Reverb",
            "slowed and reverb" to "Slowed + Reverb",
            "slowed & reverb" to "Slowed + Reverb",
            "slowed reverb" to "Slowed + Reverb",
            "radio edit" to "Radio Edit",
            "sped up" to "Sped Up",
            "spedup" to "Sped Up",
            "speed up" to "Sped Up",
            "lo-fi" to "Lo-Fi",
            "lo fi" to "Lo-Fi",
            "lofi" to "Lo-Fi",
            "instrumental" to "Instrumental",
            "karaoke" to "Karaoke",
            "acoustic" to "Acoustic",
            "extended" to "Extended",
            "remix" to "Remix",
            "slowed" to "Slowed",
            "reverb" to "Reverb",
            "live" to "Live",
            "cover" to "Cover",
            "demo" to "Demo",
            "edit" to "Edit"
        )

        val TRAILING_TAG_PATTERNS: List<Pair<String, String>> =
            TAG_PATTERNS.sortedByDescending { it.first.length }

        val VERSION_TAG_ALTERNATION: String = TAG_PATTERNS
            .sortedByDescending { it.first.length }
            .joinToString("|") { (phrase, _) ->
                "(?:" + phrase.split(Regex("\\s+")).joinToString("\\s*") {
                    Regex.escape(it)
                } + ")"
            }

        val ALIAS_GENRES = listOf(
            "hip hop" to "Hip-Hop",
            "hiphop" to "Hip-Hop",
            "r and b" to "R&B",
            "rnb" to "R&B",
            "dnb" to "Drum & Bass",
            "drum and bass" to "Drum & Bass",
            "edm" to "Electronic",
            "ukrap" to "UK Rap",
            "uk drill" to "Drill",
            "afro" to "Afrobeat",
            "afrobeats" to "Afrobeat"
        )
    }
}
