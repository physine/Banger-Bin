package org.schabi.newpipe.music.commands

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Allowlisted command intents. The *AI* subset is what the DeepSeek planner may return. */
enum class CommandIntent(val aiAllowed: Boolean) {
    CREATE_PLAYLIST(true),
    PLAY(true),
    QUEUE(true),
    SEARCH(true),
    BIN_TRACK(true),
    DOWNLOAD(true),
    LIST_ALBUMS(true),
    DOWNLOAD_ALBUM(true),
    MIX(true),
    FILTER_LIBRARY(true),
    TAG(true),
    RADIO(true),
    SLEEP_TIMER(true),
    UNKNOWN(true),
    OPEN_PLAYLIST(true),
    RENAME_PLAYLIST(true),
    DELETE_PLAYLIST(true),
    ADD_TO_PLAYLIST(true),
    REMOVE_FROM_PLAYLIST(true),
    ADD_TRACK(true),
    EDIT_TRACK(true),
    DELETE_TRACK(true),
    // Local fast-path controls. These never come from the AI planner.
    PAUSE(false),
    RESUME(false),
    NEXT(false),
    PREVIOUS(false),
    STOP(false),
    CLEAR_QUEUE(false),
    VOLUME(false),
    MUTE(false),
    SHUFFLE(false),
    REPEAT(false),
    LIKE(false),
    UNLIKE(false);

    companion object {
        fun fromNameOrNull(name: String?): CommandIntent? =
            entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) }
    }
}

enum class CommandSource { LOCAL, DEEPSEEK }

enum class CommandTranscriptSource { TEXT, VOICE }

data class CommandParams(
    val playlistName: String? = null,
    val artist: String? = null,
    val title: String? = null,
    val genre: String? = null,
    val versionTags: List<String> = emptyList(),
    val source: String? = null,
    val durationMinutes: Int = 0,
    val trackCount: Int = 0,
    val mood: String? = null,
    val sort: String? = null,
    val query: String? = null,
    val rawCommand: String = "",
    // Internal extensions used by local parsing; the DeepSeek schema leaves these absent.
    val excludeVersionTags: List<String> = emptyList(),
    val excludeRepeats: Boolean = false,
    val shuffle: Boolean = false,
    val queueNext: Boolean = false,
    val repeatMode: String? = null,
    val volumePercent: Int? = null,
    val lossless: Boolean = false,
    val album: String? = null,
    /** Album titles named in the command; empty means show the artist's albums to choose from. */
    val albums: List<String> = emptyList(),
    val era: String? = null,
    val playAfterCreate: Boolean = false,
    val newName: String? = null,
    val newTitle: String? = null,
    val newArtist: String? = null,
    val newAlbum: String? = null,
    val newGenre: String? = null,
    val newVersionTags: List<String> = emptyList(),
    val newFavorite: Boolean? = null
)

data class CommandPlan(
    val intent: CommandIntent,
    val params: CommandParams = CommandParams(),
    val requiresConfirmation: Boolean = false,
    val confidence: Float = 1f
)

sealed interface CommandParseOutcome {
    data class Plan(val plan: CommandPlan, val source: CommandSource) : CommandParseOutcome
    data class NeedsAi(val message: String) : CommandParseOutcome
    data class Error(val message: String) : CommandParseOutcome
}

/** A concrete remote candidate that can be turned into a Room track only at execution time. */
data class CommandSong(
    val serviceId: Int,
    val url: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnailUrl: String?
)

/** One playlist/mix item. Local items already have a Room id; remote items are inserted on Confirm. */
data class PreparedTrack(
    val existingTrackId: Long? = null,
    val song: CommandSong? = null,
    val title: String,
    val artist: String,
    val durationMs: Long = 0,
    val versionTags: Set<String> = emptySet()
)

sealed interface CommandPreparation {
    data class Playlist(
        val playlistName: String,
        val tracks: List<PreparedTrack>,
        val summary: String
    ) : CommandPreparation

    data class Tracks(
        val tracks: List<PreparedTrack>,
        val lossless: Boolean,
        val summary: String
    ) : CommandPreparation

    data class Albums(
        val albums: List<PreparedAlbum>,
        val summary: String
    ) : CommandPreparation

    data class Summary(val text: String) : CommandPreparation
}

/** Metadata-only album result from the catalog; tracks are resolved only when downloading. */
data class CommandAlbum(
    val id: String,
    val title: String,
    val artist: String,
    val releaseDate: String? = null,
    val recordType: String? = null,
    val artworkUrl: String? = null,
    val trackCount: Int? = null
)

data class CommandAlbumTrack(
    val title: String,
    val artist: String = "",
    val durationMs: Long = 0L
)

/** Artist profile assembled from Deezer metadata for the artist page opened from the player. */
data class ArtistCatalogProfile(
    val artist: CommandArtist,
    val albums: List<CommandAlbum>,
    val topTracks: List<CommandArtistTrack>
)

data class CommandArtist(
    val id: String,
    val name: String,
    val imageUrl: String? = null
)

data class CommandArtistTrack(
    val title: String,
    val artist: String = "",
    val albumTitle: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long = 0L
)

data class PreparedAlbum(
    val album: CommandAlbum,
    val tracks: List<CommandAlbumTrack>
)

sealed interface CommandPreparationOutcome {
    data class Ready(val preparation: CommandPreparation) : CommandPreparationOutcome
    data class Failed(val message: String) : CommandPreparationOutcome
}

/** Filter requested by a FILTER_LIBRARY command; applied by LibraryScreen. */
sealed class CommandLibraryFilter(val label: String) {
    data class Text(val query: String) : CommandLibraryFilter("Search: $query")
    data object Lossless : CommandLibraryFilter("Lossless audio only")
    data object MissingGenre : CommandLibraryFilter("Missing genre")
    data object Liked : CommandLibraryFilter("Liked songs")
    data class DownloadedWithin(val days: Int) : CommandLibraryFilter(
        "Downloaded in the last $days days"
    )
    data class ArtistsNotPlayed(val days: Int) : CommandLibraryFilter(
        "Artists not played in $days days"
    )
}

/** One option shown when a command resolves to multiple plausible songs. */
data class CommandChoice(
    val localTrackId: Long? = null,
    val song: CommandSong? = null,
    val title: String,
    val artist: String,
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null
)

/** Result of executing a plan. Playlist ids let the UI open the result; undo is a real action. */
data class CommandOutcome(
    val message: String,
    val openPlaylistId: Long? = null,
    val openPlaylistAutomatically: Boolean = false,
    val undo: (suspend () -> Unit)? = null,
    val openSearchQuery: String? = null,
    val openSearchServiceId: Int? = null,
    val libraryFilter: CommandLibraryFilter? = null,
    val choices: List<CommandChoice> = emptyList(),
    val choicePrompt: String? = null,
    val albums: List<CommandAlbum> = emptyList(),
    val albumPrompt: String? = null
)

/** JSON for the plan schema (also used for CommandHistory.planJson). */
object CommandPlanJson {

    fun encode(plan: CommandPlan): String = JSONObject()
        .put("intent", plan.intent.name)
        .put("params", encodeParams(plan.params))
        .put("requiresConfirmation", plan.requiresConfirmation)
        .put("confidence", plan.confidence.toDouble())
        .toString()

    fun decode(
        raw: String,
        fallbackRawCommand: String = "",
        aiOnly: Boolean = false
    ): CommandPlan? = runCatching {
        val root = JSONObject(raw)
        val intent = CommandIntent.fromNameOrNull(root.optString("intent"))
            ?: return@runCatching null
        if (aiOnly && !intent.aiAllowed) {
            return@runCatching null
        }
        val paramsJson = root.optJSONObject("params") ?: JSONObject()
        val params = decodeParams(paramsJson, fallbackRawCommand)
        val confidence = root.optDouble("confidence", 1.0)
            .takeIf { !it.isNaN() }
            ?.coerceIn(0.0, 1.0)
            ?.toFloat()
            ?: 0f
        CommandPlan(
            intent = intent,
            params = params,
            requiresConfirmation = root.optBoolean("requiresConfirmation", false),
            confidence = confidence
        )
    }.getOrNull()

    private fun encodeParams(params: CommandParams): JSONObject = JSONObject()
        .put("playlistName", params.playlistName ?: JSONObject.NULL)
        .put("artist", params.artist ?: JSONObject.NULL)
        .put("title", params.title ?: JSONObject.NULL)
        .put("genre", params.genre ?: JSONObject.NULL)
        .put("versionTags", JSONArray(params.versionTags))
        .put("source", params.source ?: JSONObject.NULL)
        .put("durationMinutes", params.durationMinutes)
        .put("trackCount", params.trackCount)
        .put("mood", params.mood ?: JSONObject.NULL)
        .put("sort", params.sort ?: JSONObject.NULL)
        .put("query", params.query ?: JSONObject.NULL)
        .put("rawCommand", params.rawCommand)
        .put("excludeVersionTags", JSONArray(params.excludeVersionTags))
        .put("excludeRepeats", params.excludeRepeats)
        .put("shuffle", params.shuffle)
        .put("queueNext", params.queueNext)
        .put("repeatMode", params.repeatMode ?: JSONObject.NULL)
        .put("volumePercent", params.volumePercent ?: JSONObject.NULL)
        .put("lossless", params.lossless)
        .put("album", params.album ?: JSONObject.NULL)
        .put("albums", JSONArray(params.albums))
        .put("era", params.era ?: JSONObject.NULL)
        .put("playAfterCreate", params.playAfterCreate)
        .put("newName", params.newName ?: JSONObject.NULL)
        .put("newTitle", params.newTitle ?: JSONObject.NULL)
        .put("newArtist", params.newArtist ?: JSONObject.NULL)
        .put("newAlbum", params.newAlbum ?: JSONObject.NULL)
        .put("newGenre", params.newGenre ?: JSONObject.NULL)
        .put("newVersionTags", JSONArray(params.newVersionTags))
        .put("newFavorite", params.newFavorite ?: JSONObject.NULL)

    private fun decodeParams(json: JSONObject, fallbackRawCommand: String): CommandParams {
        val raw = json.optString("rawCommand", "").trim()
            .ifEmpty { fallbackRawCommand.trim() }
        return CommandParams(
            playlistName = nullableString(json, "playlistName"),
            artist = nullableString(json, "artist"),
            title = nullableString(json, "title"),
            genre = nullableString(json, "genre"),
            versionTags = stringList(json.optJSONArray("versionTags")),
            source = nullableString(json, "source"),
            durationMinutes = json.optInt("durationMinutes", 0).coerceAtLeast(0),
            trackCount = json.optInt("trackCount", 0).coerceIn(0, 500),
            mood = nullableString(json, "mood"),
            sort = nullableString(json, "sort"),
            query = nullableString(json, "query"),
            rawCommand = raw,
            excludeVersionTags = stringList(json.optJSONArray("excludeVersionTags")),
            excludeRepeats = json.optBoolean("excludeRepeats", false),
            shuffle = json.optBoolean("shuffle", false),
            queueNext = json.optBoolean("queueNext", false),
            repeatMode = nullableString(json, "repeatMode"),
            volumePercent = nullableInt(json, "volumePercent"),
            lossless = json.optBoolean("lossless", false),
            album = nullableString(json, "album"),
            albums = stringList(json.optJSONArray("albums")),
            era = nullableString(json, "era"),
            playAfterCreate = json.optBoolean("playAfterCreate", false),
            newName = nullableString(json, "newName"),
            newTitle = nullableString(json, "newTitle"),
            newArtist = nullableString(json, "newArtist"),
            newAlbum = nullableString(json, "newAlbum"),
            newGenre = nullableString(json, "newGenre"),
            newVersionTags = stringList(json.optJSONArray("newVersionTags")),
            newFavorite = nullableBoolean(json, "newFavorite")
        )
    }

    private fun nullableString(json: JSONObject, key: String): String? {
        if (!json.has(key) || json.isNull(key)) {
            return null
        }
        return json.optString(key, "").trim().takeIf { it.isNotEmpty() }
    }

    private fun nullableInt(json: JSONObject, key: String): Int? {
        if (!json.has(key) || json.isNull(key)) {
            return null
        }
        val value = json.optInt(key, -1)
        return value.takeIf { it >= 0 }
    }

    private fun nullableBoolean(json: JSONObject, key: String): Boolean? {
        if (!json.has(key) || json.isNull(key)) {
            return null
        }
        return json.optBoolean(key)
    }

    private fun stringList(array: JSONArray?): List<String> {
        if (array == null) {
            return emptyList()
        }
        val out = ArrayList<String>()
        for (index in 0 until array.length()) {
            val value = array.optString(index, "").trim()
            if (value.isNotEmpty()) {
                out += value
            }
        }
        return out
    }
}

data class CommandHistoryItem(
    val id: Long,
    val rawText: String,
    val transcriptSource: CommandTranscriptSource,
    val executed: Boolean,
    val timestamp: Long
)

fun CommandPlan.describeForHistory(): String = CommandPlanJson.encode(this)

fun String.titleCaseWords(): String =
    split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
