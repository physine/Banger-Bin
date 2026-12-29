package org.schabi.newpipe.music.commands

import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.music.data.MusicPreferences
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.enrichment.DeepSeekClient
import org.schabi.newpipe.music.enrichment.DeepSeekKeyStore
import org.schabi.newpipe.music.enrichment.DeepSeekTaxonomy
import org.schabi.newpipe.music.enrichment.executeDeepSeekRequest
import java.util.Locale

data class CommandAiContext(
    val currentTrack: TrackEntity? = null,
    val sources: List<String> = listOf("YouTube", "SoundCloud", "Bandcamp", "Local"),
    val installedPlugins: List<String> = emptyList()
)

/**
 * Turns commands that the offline fast path cannot parse into a strict CommandPlan using the
 * existing DeepSeek API key. Only command text and minimal metadata are sent; audio and file
 * paths never leave the phone. Invalid output is rejected instead of executed.
 */
class CommandAiPlanner(
    private val keyStore: DeepSeekKeyStore,
    private val preferences: MusicPreferences
) {
    private val localParser = CommandLocalParser()

    suspend fun plan(raw: String, context: CommandAiContext): CommandParseOutcome {
        if (!preferences.commandAiEnabled.value) {
            return CommandParseOutcome.NeedsAi(
                "That command needs the AI parser, which is turned off in Command settings."
            )
        }
        val apiKey = keyStore.read()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return CommandParseOutcome.NeedsAi(
                "That command needs the AI parser. Add a DeepSeek API key in Profile → " +
                    "Metadata enrichment."
            )
        val cap = preferences.deepseekMonthlyTokenCap.value
        if (cap <= 0L || preferences.deepseekTokensUsedThisMonth() >= cap) {
            return CommandParseOutcome.Error("The monthly DeepSeek token cap has been reached.")
        }
        val model = preferences.deepseekModel.value.trim().ifEmpty { "deepseek-chat" }
        val system = buildString {
            appendLine(
                "You are Banger Bin's in-app music command planner. Return ONLY one valid JSON " +
                    "object, no prose and no markdown. Use this exact schema:"
            )
            appendLine(
                """{"intent":"CREATE_PLAYLIST|PLAY|QUEUE|SEARCH|BIN_TRACK|DELETE_TRACK|""" +
                    """DOWNLOAD|LIST_ALBUMS|DOWNLOAD_ALBUM|MIX|FILTER_LIBRARY|TAG|RADIO|""" +
                    """SLEEP_TIMER|OPEN_PLAYLIST|RENAME_PLAYLIST|DELETE_PLAYLIST|""" +
                    """ADD_TO_PLAYLIST|REMOVE_FROM_PLAYLIST|ADD_TRACK|EDIT_TRACK|UNKNOWN",""" +
                    """"params":{"""
            )
            appendLine(
                """"playlistName":"string|null","artist":"string|null","title":"string|null","""
            )
            appendLine(
                """"album":"string|null","albums":["album title"],"genre":"string|null","""
            )
            appendLine(
                """"versionTags":["Slowed"],"source":"YOUTUBE|SOUNDCLOUD|"""
            )
            appendLine(
                """BANDCAMP|LOCAL|null","durationMinutes":0,"trackCount":0,"mood":"gym|focus|sleep|"""
            )
            appendLine(
                """"party|null","sort":"TOP|RECENT|LIKED|null","query":"string|null","""
            )
            appendLine(
                """"newName":"string|null","newTitle":"string|null","newArtist":"string|null","""
            )
            appendLine(
                """"newAlbum":"string|null","newGenre":"string|null","newVersionTags":["Live"],"""
            )
            appendLine(
                """"newFavorite":true|null,"playAfterCreate":false,"""
            )
            appendLine(""""rawCommand":"the original command"},"requiresConfirmation":true,""")
            appendLine(""""confidence":0.0}""")
            appendLine("Rules:")
            appendLine("- intent must be one of the listed intents only.")
            appendLine("- Never return URLs, file paths, track ids or invented metadata.")
            appendLine("- FORMAT: genre must be from the canonical genre whitelist below.")
            appendLine(
                "- versionTags must be from: " +
                    DeepSeekTaxonomy.VERSION_TAG_WHITELIST.joinToString(", ")
            )
            appendLine("- source is null unless the user explicitly asked for a source.")
            appendLine(
                "- If the user asks for no slowed/remix/live versions, set versionTags to [] " +
                    "and keep the exclusion wording out of query; the app handles exclusions."
            )
            appendLine("- requiresConfirmation=true for playlist/mix/bin/delete/large operations.")
            appendLine("- confidence is 0..1; set UNKNOWN with confidence<0.6 when unsure.")
            appendLine("- The app resolves artist/title against the library and extractor. " +
                "Use query for a free-text search request.")
            appendLine("- CREATE_PLAYLIST for any artist: set artist and sort TOP; leave " +
                "playlistName null unless the user named it. Default trackCount is 20. Any artist " +
                "name is valid; never invent songs. If the user says to play/start playing the " +
                "playlist right after creating it, set playAfterCreate=true.")
            appendLine("- MIX: set mood, durationMinutes, trackCount and versionTags as requested. " +
                "Set playAfterCreate=true when the user also says to play it.")
            appendLine("- OPEN_PLAYLIST: set playlistName. RENAME_PLAYLIST: set playlistName and " +
                "newName. DELETE_PLAYLIST: set playlistName.")
            appendLine("- ADD_TO_PLAYLIST / REMOVE_FROM_PLAYLIST: set playlistName and identify " +
                "the track with query/artist/title; use trackCount only when the user asks for " +
                "several songs. ADD_TRACK adds a song from search to the library; set " +
                "playlistName too if it should also be added to a playlist.")
            appendLine("- EDIT_TRACK: identify the existing song with query/artist/title, then set " +
                "newTitle, newArtist, newAlbum, newGenre, newVersionTags and/or newFavorite to " +
                "the requested values. DELETE_TRACK: identify the song like BIN_TRACK.")
            appendLine("- For CREATE_PLAYLIST/MIX/ADD_TRACK/EDIT_TRACK, the app resolves and " +
                "executes the operation; do not emit URLs, file paths, ids or raw SQL.")
            appendLine("- FILTER_LIBRARY: put the filter in query, for example 'lossless', " +
                "'missing genre', 'liked', 'downloaded 7 days' or 'artists not played 90 days'.")
            appendLine("- BIN_TRACK: use query 'current' for the current track. If the user also " +
                "asks to download a FLAC/lossless version, keep intent BIN_TRACK and set source to " +
                "BANDCAMP when they named it; the app merges the download step from the wording.")
            appendLine("- TAG: set genre and/or versionTags. RADIO: use query 'current' or " +
                "artist/title. SLEEP_TIMER: durationMinutes > 0 sets it, 0 cancels it.")
            appendLine("- PLAY/QUEUE/SEARCH: set query/artist/title, versionTags, source, shuffle " +
                "and queueNext when the wording asks for them. For an album, use query " +
                "\"album <name>\".")
            appendLine("- LIST_ALBUMS: set artist for \"show me albums by X\" / \"what albums " +
                "does X have\". DOWNLOAD_ALBUM: set artist and albums to every album title the " +
                "user named (one or several, e.g. [\"Konnichiwa\", \"Ignorance Is Bliss\"]). " +
                "If they ask to download an artist's albums without naming any, set artist and " +
                "leave albums empty so the app shows the tickable album list.")
        }
        val user = JSONObject()
            .put("command", raw)
            .put("context", JSONObject().apply {
                put("currentTrack", context.currentTrack?.let { track ->
                    JSONObject()
                        .put("title", track.title)
                        .put("artist", track.primaryArtistName ?: track.artist)
                        .put("durationMs", track.durationMs)
                } ?: JSONObject.NULL)
                put("availableSources", JSONArray(context.sources))
                put("genres", JSONArray(DeepSeekTaxonomy.GENRE_WHITELIST))
                put("installedPlugins", JSONArray(context.installedPlugins))
            })
            .toString()
        val payload = JSONObject()
            .put("model", model)
            .put("temperature", 0.1)
            .put("response_format", JSONObject().put("type", "json_object"))
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", user))
            )
            .toString()
        val request = Request.Builder()
            .url(DeepSeekClient.ENDPOINT)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", JSON_MEDIA_TYPE.toString())
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val content = try {
            executeDeepSeekRequest(DeepSeekClient.defaultHttpClient, request).use { response ->
                if (!response.isSuccessful) {
                    return CommandParseOutcome.Error(
                        "The AI command parser is unavailable right now (HTTP ${response.code})."
                    )
                }
                val body = response.body?.string() ?: return CommandParseOutcome.Error(
                    "The AI command parser returned no response."
                )
                val json = JSONObject(body)
                val tokens = json.optJSONObject("usage")?.optLong("total_tokens", 0L) ?: 0L
                if (tokens > 0L) {
                    preferences.addDeepseekTokens(tokens)
                }
                json.optJSONArray("choices")
                    ?.optJSONObject(0)?.optJSONObject("message")
                    ?.optString("content", "")
                    ?: ""
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return CommandParseOutcome.Error(
                "Could not reach the AI command parser. Check your connection."
            )
        }
        val plan = parsePlan(content, raw) ?: return CommandParseOutcome.Error(
            "The AI parser returned a command I couldn't safely execute."
        )
        return CommandParseOutcome.Plan(plan, CommandSource.DEEPSEEK)
    }

    private fun parsePlan(content: String, raw: String): CommandPlan? {
        val jsonText = extractJsonObject(content) ?: return null
        val decoded = CommandPlanJson.decode(jsonText, fallbackRawCommand = raw, aiOnly = true)
            ?: return null
        val params = decoded.params
        val source = params.source?.trim()?.uppercase(Locale.ROOT)?.let { value ->
            if (value in ALLOWED_SOURCES) value else null
        }
        val sort = params.sort?.trim()?.uppercase(Locale.ROOT)?.let { value ->
            if (value in ALLOWED_SORTS) value else null
        }
        val mood = params.mood?.trim()?.lowercase(Locale.ROOT)?.let { value ->
            if (value in ALLOWED_MOODS) value else null
        }
        val genre = params.genre?.trim()?.takeIf { it.isNotEmpty() }?.let { value ->
            DeepSeekTaxonomy.canonicalGenre(value) ?: value
        }
        val versionTags = DeepSeekTaxonomy.normalizeVersionTags(params.versionTags).tags
        val newGenre = params.newGenre?.trim()?.takeIf { it.isNotEmpty() }?.let { value ->
            DeepSeekTaxonomy.canonicalGenre(value) ?: value
        }
        val newVersionTags = DeepSeekTaxonomy.normalizeVersionTags(params.newVersionTags).tags
        val exclusions = localParser.exclusionTags(raw)
            .plus(params.excludeVersionTags)
            .flatMap { tag ->
                when (tag) {
                    "Slowed + Reverb" -> listOf("Slowed", "Reverb")
                    else -> listOf(tag)
                }
            }
            .distinct()
        val lossless = params.lossless ||
            Regex("(?i)\\b(flac|lossless)\\b").containsMatchIn(raw)
        val queryArtist = if (
            decoded.intent == CommandIntent.CREATE_PLAYLIST &&
            params.artist.isNullOrBlank() &&
            !params.query.isNullOrBlank() &&
            params.genre.isNullOrBlank() &&
            params.mood.isNullOrBlank() &&
            params.durationMinutes <= 0 &&
            (params.era.isNullOrBlank() && localParser.era(raw) == null) &&
            (sort == null || sort == "TOP") &&
            Regex("(?i)\\bplaylist\\s+(?:of|from|with|for)\\b").containsMatchIn(raw) &&
            params.query?.trim()?.let { query ->
                query.equals("current queue", true).not() &&
                    query.equals("radio", true).not() &&
                    !query.startsWith("album ", ignoreCase = true) &&
                    !Regex("(?i)^(?:\\d{4}|\\d{4}s|\\d0s)$").matches(query)
            } == true
        ) {
            params.query?.trim()
                ?.replace(Regex("(?i)\\s+(?:songs?|tracks?|music)$"), "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val cleaned = decoded.copy(
            params = params.copy(
                artist = params.artist?.takeIf { it.isNotBlank() } ?: queryArtist,
                query = if (queryArtist != null) null else params.query,
                sort = if (queryArtist != null) "TOP" else sort,
                trackCount = if (queryArtist != null && params.trackCount <= 0) {
                    20
                } else {
                    params.trackCount
                },
                source = source,
                mood = mood,
                genre = genre,
                versionTags = versionTags,
                excludeVersionTags = exclusions,
                excludeRepeats = params.excludeRepeats || localParser.excludesRepeats(raw),
                lossless = lossless,
                newGenre = newGenre,
                newVersionTags = newVersionTags,
                playAfterCreate = params.playAfterCreate || localParser.playsAfterCreate(raw),
                rawCommand = raw
            )
        )
        return cleaned
    }

    private fun extractJsonObject(content: String): String? {
        var text = content.trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```")
            if (text.startsWith("json", ignoreCase = true)) {
                text = text.substring(4)
            }
            if (text.endsWith("```")) {
                text = text.removeSuffix("```")
            }
            text = text.trim()
        }
        if (text.startsWith("{")) {
            return text
        }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        return if (start >= 0 && end > start) text.substring(start, end + 1) else null
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val ALLOWED_SOURCES = setOf("YOUTUBE", "SOUNDCLOUD", "BANDCAMP", "LOCAL")
        val ALLOWED_SORTS = setOf("TOP", "RECENT", "LIKED")
        val ALLOWED_MOODS = setOf("gym", "focus", "sleep", "party")
    }
}
