package org.schabi.newpipe.music.sync

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The sync file could not be understood, so it must not be overwritten blindly. */
class InvalidSyncDataException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

/** The sync file was written by a newer PipeMusic with a format this version cannot read. */
class UnsupportedSyncFormatException(val version: Int) :
    Exception("Unsupported sync format version $version")

/**
 * Reads and writes the JSON document kept in the user's GitHub repository. The document is
 * pretty-printed so that it stays readable and produces small diffs in the repository history.
 */
object SyncCodec {

    const val FORMAT = "pipemusic.library"
    const val VERSION = 1

    fun encode(library: SyncLibrary, updatedAt: Long, client: String): ByteArray {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("updatedAt", updatedAt)
        root.put("client", client)
        val playlists = JSONArray()
        library.normalized().playlists.forEach { playlist ->
            playlists.put(
                JSONObject()
                    .put("id", playlist.uid)
                    .put("name", playlist.name)
                    .put("createdAt", playlist.createdAt)
                    .put("tracks", tracksToJson(playlist.tracks))
            )
        }
        root.put("playlists", playlists)
        root.put("favorites", tracksToJson(library.favorites.distinctBy(SyncTrack::key)))
        return (root.toString(2) + "\n").toByteArray(Charsets.UTF_8)
    }

    /**
     * @throws UnsupportedSyncFormatException for documents of a newer format version
     * @throws InvalidSyncDataException for anything that is not a PipeMusic sync document
     */
    fun decode(bytes: ByteArray): SyncLibrary {
        val root = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: JSONException) {
            throw InvalidSyncDataException("Sync file is not valid JSON", e)
        }
        if (root.optString("format") != FORMAT) {
            throw InvalidSyncDataException("Not a PipeMusic sync file")
        }
        val version = root.optInt("version", -1)
        if (version < 1) {
            throw InvalidSyncDataException("Missing sync format version")
        }
        if (version > VERSION) {
            throw UnsupportedSyncFormatException(version)
        }
        val playlists = ArrayList<SyncPlaylist>()
        val playlistArray = root.optJSONArray("playlists") ?: JSONArray()
        for (i in 0 until playlistArray.length()) {
            val item = playlistArray.optJSONObject(i) ?: continue
            val uid = item.text("id").trim()
            if (uid.isEmpty()) {
                continue
            }
            playlists.add(
                SyncPlaylist(
                    uid = uid,
                    name = item.text("name"),
                    createdAt = item.optLong("createdAt", 0),
                    tracks = tracksFromJson(item.optJSONArray("tracks"))
                )
            )
        }
        return SyncLibrary(
            playlists = playlists,
            favorites = tracksFromJson(root.optJSONArray("favorites"))
        ).normalized()
    }

    private fun tracksToJson(tracks: List<SyncTrack>): JSONArray {
        val array = JSONArray()
        tracks.distinctBy(SyncTrack::key).forEach { track ->
            val json = JSONObject()
                .put("service", track.serviceId)
                .put("url", track.url)
                .put("title", track.title)
            if (track.artist.isNotEmpty()) {
                json.put("artist", track.artist)
            }
            if (track.album.isNotEmpty()) {
                json.put("album", track.album)
            }
            if (track.durationMs > 0) {
                json.put("duration", track.durationMs)
            }
            track.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { json.put("thumbnail", it) }
            array.put(json)
        }
        return array
    }

    private fun tracksFromJson(array: JSONArray?): List<SyncTrack> {
        if (array == null) {
            return emptyList()
        }
        val tracks = ArrayList<SyncTrack>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val url = item.text("url").trim()
            if (url.isEmpty() || !item.has("service")) {
                continue
            }
            tracks.add(
                SyncTrack(
                    serviceId = item.optInt("service"),
                    url = url,
                    title = item.text("title"),
                    artist = item.text("artist"),
                    album = item.text("album"),
                    durationMs = item.optLong("duration", 0).coerceAtLeast(0),
                    thumbnailUrl = item.text("thumbnail").takeIf { it.isNotBlank() }
                )
            )
        }
        return tracks
    }

    /** org.json turns an explicit JSON null into the text "null"; treat it as missing. */
    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)
}
