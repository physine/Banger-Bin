package org.schabi.newpipe.music.discovery

import android.annotation.SuppressLint
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * File-backed discovery cache. The Home feed, provider responses and DeepSeek plans are plain JSON
 * under the app's private files directory, so the app stays offline-readable without a Room
 * migration. Hidden artists live in a small private SharedPreferences file.
 */
class DiscoveryStore(context: Context) {

    private val root = File(context.filesDir, "discovery")
    private val feedFile = File(root, "feed.json")
    private val cacheDir = File(root, "cache")
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadFeed(): DiscoveryFeed? = runCatching {
        if (!feedFile.exists()) {
            null
        } else {
            DiscoveryCodec.decode(feedFile.readText())
        }
    }.getOrNull()

    fun saveFeed(feed: DiscoveryFeed) {
        runCatching {
            root.mkdirs()
            val temp = File(root, "feed.json.tmp")
            temp.writeText(DiscoveryCodec.encode(feed))
            if (feedFile.exists()) {
                feedFile.delete()
            }
            if (!temp.renameTo(feedFile)) {
                feedFile.writeText(temp.readText())
                temp.delete()
            }
        }
    }

    /** Advances and returns the refresh-rotation slot; callers use it to vary Fresh seeds. */
    @Synchronized
    fun nextRefreshIndex(size: Int): Int {
        if (size <= 0) {
            return 0
        }
        val current = prefs.getInt(KEY_REFRESH_ROTATION, 0)
        prefs.edit().putInt(KEY_REFRESH_ROTATION, (current + 1) % 1_000_000).apply()
        return current % size
    }

    fun loadHiddenArtists(): Set<String> =
        prefs.getStringSet(KEY_HIDDEN_ARTISTS, emptySet())?.toSet() ?: emptySet()

    @SuppressLint("UseKtx")
    fun addHiddenArtist(name: String): Set<String> {
        val clean = name.trim()
        if (clean.isEmpty()) {
            return loadHiddenArtists()
        }
        val updated = loadHiddenArtists().toMutableSet()
        updated.add(clean)
        prefs.edit().putStringSet(KEY_HIDDEN_ARTISTS, updated).apply()
        return updated
    }

    /** Cached response body for [key], if younger than [ttlMs]. */
    fun getCached(key: String, ttlMs: Long = Long.MAX_VALUE): String? = runCatching {
        val file = cacheFile(key)
        if (!file.exists()) {
            return@runCatching null
        }
        val json = JSONObject(file.readText())
        val savedAt = json.optLong("savedAt", 0L)
        if (ttlMs != Long.MAX_VALUE && System.currentTimeMillis() - savedAt > ttlMs) {
            return@runCatching null
        }
        json.optString("body", "").takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun putCached(key: String, body: String) {
        runCatching {
            cacheDir.mkdirs()
            cacheFile(key).writeText(
                JSONObject()
                    .put("savedAt", System.currentTimeMillis())
                    .put("body", body)
                    .toString()
            )
        }
    }

    private fun cacheFile(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(cacheDir, "$digest.json")
    }

    private companion object {
        const val PREFS = "pipemusic_discovery"
        const val KEY_HIDDEN_ARTISTS = "hidden_artists"
        const val KEY_REFRESH_ROTATION = "refresh_rotation"
    }
}

/** Manual JSON codec for the cached Home feed (no Room schema changes). */
object DiscoveryCodec {

    fun encode(feed: DiscoveryFeed): String = JSONObject()
        .put("generatedAt", feed.generatedAt)
        .put("fromCache", feed.fromCache)
        .put("becauseTitle", feed.becauseTitle ?: JSONObject.NULL)
        .put("dailyMixes", JSONArray().apply { feed.dailyMixes.forEach { put(encodeMix(it)) } })
        .put("because", entries(feed.because))
        .put("fresh", entries(feed.fresh))
        .toString()

    fun decode(raw: String): DiscoveryFeed? = runCatching {
        val json = JSONObject(raw)
        DiscoveryFeed(
            generatedAt = json.optLong("generatedAt", 0L),
            dailyMixes = array(json.optJSONArray("dailyMixes")).mapNotNull { decodeMix(it) },
            becauseTitle = nullableString(json, "becauseTitle"),
            because = entries(json.optJSONArray("because")),
            fresh = entries(json.optJSONArray("fresh")),
            fromCache = json.optBoolean("fromCache", false)
        )
    }.getOrNull()

    private fun encodeMix(mix: DiscoveryMix): JSONObject = JSONObject()
        .put("id", mix.id)
        .put("title", mix.title)
        .put("subtitle", mix.subtitle)
        .put("artworkUrl", mix.artworkUrl ?: JSONObject.NULL)
        .put("entries", entries(mix.entries))

    private fun decodeMix(json: JSONObject): DiscoveryMix? {
        val id = json.optString("id", "")
        if (id.isEmpty()) {
            return null
        }
        return DiscoveryMix(
            id = id,
            title = json.optString("title", ""),
            subtitle = json.optString("subtitle", ""),
            artworkUrl = nullableString(json, "artworkUrl"),
            entries = entries(json.optJSONArray("entries"))
        )
    }

    private fun entries(entries: List<DiscoveryEntry>): JSONArray =
        JSONArray().apply { entries.forEach { put(encodeEntry(it)) } }

    private fun entries(array: JSONArray?): List<DiscoveryEntry> =
        array(array).mapNotNull { decodeEntry(it) }

    private fun encodeEntry(entry: DiscoveryEntry): JSONObject = JSONObject()
        .put("id", entry.id)
        .put("title", entry.title)
        .put("artist", entry.artist)
        .put("artworkUrl", entry.artworkUrl ?: JSONObject.NULL)
        .put("durationHintSec", entry.durationHintSec ?: JSONObject.NULL)
        .put("source", entry.source.name)
        .put("reasonLabel", entry.reasonLabel)
        .put("confidence", entry.confidence.toDouble())
        .put("type", entry.type.name)
        .put("mixTitle", entry.mixTitle ?: JSONObject.NULL)
        .put("localTrackId", entry.localTrackId ?: JSONObject.NULL)
        .put("existingTrackId", entry.existingTrackId ?: JSONObject.NULL)
        .put("variantOfTrackId", entry.variantOfTrackId ?: JSONObject.NULL)
        .put("ownership", entry.ownership.name)
        .put("queryOrUrl", entry.queryOrUrl)
        .put(
            "resolvedSong",
            entry.resolvedSong?.let { song ->
                JSONObject()
                    .put("serviceId", song.serviceId)
                    .put("url", song.url)
                    .put("title", song.title)
                    .put("artist", song.artist)
                    .put("durationMs", song.durationMs)
                    .put("thumbnailUrl", song.thumbnailUrl ?: JSONObject.NULL)
            } ?: JSONObject.NULL
        )

    private fun decodeEntry(json: JSONObject): DiscoveryEntry? {
        val id = json.optString("id", "")
        if (id.isEmpty()) {
            return null
        }
        val resolved = json.optJSONObject("resolvedSong")?.let { song ->
            DiscoverySong(
                serviceId = song.optInt("serviceId", 0),
                url = song.optString("url", ""),
                title = song.optString("title", ""),
                artist = song.optString("artist", ""),
                durationMs = song.optLong("durationMs", 0L),
                thumbnailUrl = nullableString(song, "thumbnailUrl")
            )
        }
        return DiscoveryEntry(
            id = id,
            title = json.optString("title", ""),
            artist = json.optString("artist", ""),
            artworkUrl = nullableString(json, "artworkUrl"),
            durationHintSec = nullableLong(json, "durationHintSec"),
            source = enumOrDefault(json.optString("source"), DiscoverySource.LOCAL),
            reasonLabel = json.optString("reasonLabel", ""),
            confidence = json.optDouble("confidence", 0.0).toFloat(),
            type = enumOrDefault(json.optString("type"), DiscoveryEntryType.FRESH),
            mixTitle = nullableString(json, "mixTitle"),
            localTrackId = nullableLong(json, "localTrackId"),
            resolvedSong = resolved,
            existingTrackId = nullableLong(json, "existingTrackId"),
            variantOfTrackId = nullableLong(json, "variantOfTrackId"),
            ownership = enumOrDefault(json.optString("ownership"), DiscoveryOwnership.UNIQUE),
            queryOrUrl = json.optString("queryOrUrl", "")
        )
    }

    private fun array(array: JSONArray?): List<JSONObject> {
        if (array == null) {
            return emptyList()
        }
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private fun nullableString(json: JSONObject, key: String): String? {
        if (!json.has(key) || json.isNull(key)) {
            return null
        }
        return json.optString(key, "").takeIf { it.isNotEmpty() }
    }

    private fun nullableLong(json: JSONObject, key: String): Long? {
        if (!json.has(key) || json.isNull(key)) {
            return null
        }
        return json.optLong(key, 0L)
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(value: String, fallback: T): T =
        runCatching { enumValueOf<T>(value.uppercase(Locale.ROOT)) }.getOrDefault(fallback)
}
