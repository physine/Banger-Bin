package org.schabi.newpipe.music.commands

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.schabi.newpipe.music.data.library.MetadataNormalizer
import org.schabi.newpipe.music.discovery.DiscoveryMatch
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Album metadata lookup through Deezer's public API, already used by discovery. The catalog only
 * returns titles, artists and durations; actual audio is still resolved through the normal
 * extractor/search/download pipeline by [CommandEngine]. Results are cached in memory for the
 * lifetime of the process so a preview and its confirmation do not fetch the same album twice.
 */
class AlbumCatalog(
    private val http: OkHttpClient = defaultHttpClient
) {

    private val artistCache = ConcurrentHashMap<String, ArtistRef>()
    private val artistAlbumsCache = ConcurrentHashMap<String, List<CommandAlbum>>()
    private val artistTopTracksCache = ConcurrentHashMap<String, List<CommandArtistTrack>>()
    private val albumTracksCache = ConcurrentHashMap<String, List<CommandAlbumTrack>>()

    suspend fun albumsByArtist(artistQuery: String, limit: Int = 40): List<CommandAlbum> {
        val clean = artistQuery.trim()
        if (clean.isEmpty()) {
            return emptyList()
        }
        val key = MetadataNormalizer.normalizeName(clean)
        val cached = artistAlbumsCache[key] ?: run {
            val artist = findArtist(clean) ?: return emptyList()
            val items = ArrayList<JSONObject>()
            var next: String? = "$DEEZER/artist/${artist.id}/albums?limit=50"
            var pages = 0
            while (next != null && pages < MAX_ALBUM_PAGES) {
                val json = getJson(next) ?: break
                val data = json.optJSONArray("data") ?: break
                for (index in 0 until data.length()) {
                    data.optJSONObject(index)?.let { items += it }
                }
                next = (json.opt("next") as? String)?.takeIf { it.isNotBlank() }
                pages++
            }
            val albums = items.mapNotNull { item ->
                val type = item.optString("record_type", "").trim()
                if (type.equals("single", ignoreCase = true)) {
                    null
                } else {
                    parseAlbum(item, artist.name)
                }
            }.sortedWith(
                compareByDescending<CommandAlbum> { it.releaseDate ?: "" }
                    .thenByDescending { it.title.lowercase() }
            )
            artistAlbumsCache[key] = albums
            albums
        }
        return cached.take(limit.coerceAtLeast(1))
    }

    suspend fun artistProfile(
        artistQuery: String,
        albumLimit: Int = 40,
        trackLimit: Int = 10
    ): ArtistCatalogProfile? {
        val clean = artistQuery.trim()
        if (clean.isEmpty()) {
            return null
        }
        val artist = findArtist(clean) ?: return null
        val albums = albumsByArtist(clean, albumLimit)
        val topTracks = topTracks(artist.id, trackLimit)
        return ArtistCatalogProfile(
            artist = CommandArtist(
                id = artist.id,
                name = artist.name,
                imageUrl = artist.imageUrl
            ),
            albums = albums,
            topTracks = topTracks
        )
    }

    /**
     * Matches a named album against the artist's releases first and then a direct album search.
     * A small title difference (deluxe suffix, punctuation) still resolves.
     */
    suspend fun findAlbum(
        artist: String,
        albumName: String,
        knownAlbums: List<CommandAlbum>? = null
    ): CommandAlbum? {
        val cleanArtist = artist.trim()
        val cleanName = albumName.trim()
        if (cleanName.isEmpty()) {
            return null
        }
        val fromArtist = knownAlbums ?: albumsByArtist(cleanArtist, limit = 50)
        matchAlbum(cleanArtist, cleanName, fromArtist)?.let { return it }
        if (cleanArtist.isEmpty()) {
            return null
        }
        val json = getJson(
            "$DEEZER/search/album?q=${enc("$cleanArtist $cleanName")}&limit=10"
        ) ?: return null
        val data = json.optJSONArray("data") ?: return null
        val candidates = (0 until data.length()).mapNotNull { index ->
            data.optJSONObject(index)?.let { parseAlbum(it, cleanArtist) }
        }.filter { candidate ->
            DiscoveryMatch.artistSimilarity(cleanArtist, candidate.artist, candidate.title) >= 0.4
        }
        return matchAlbum(cleanArtist, cleanName, candidates)
    }

    suspend fun albumTracks(albumId: String): List<CommandAlbumTrack> {
        val cleanId = albumId.trim()
        if (cleanId.isEmpty()) {
            return emptyList()
        }
        albumTracksCache[cleanId]?.let { return it }
        val json = getJson("$DEEZER/album/$cleanId/tracks?limit=100") ?: return emptyList()
        val data = json.optJSONArray("data") ?: return emptyList()
        val tracks = (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val title = item.optString("title", "").trim()
            if (title.isEmpty()) {
                null
            } else {
                CommandAlbumTrack(
                    title = title,
                    artist = item.optJSONObject("artist")?.optString("name", "").orEmpty()
                        .trim(),
                    durationMs = item.optLong("duration", 0L).coerceAtLeast(0L) * 1000L
                )
            }
        }
        albumTracksCache[cleanId] = tracks
        return tracks
    }

    private suspend fun topTracks(artistId: String, limit: Int): List<CommandArtistTrack> {
        val cleanId = artistId.trim()
        if (cleanId.isEmpty()) {
            return emptyList()
        }
        val cacheKey = "$cleanId|${limit.coerceIn(1, 50)}"
        artistTopTracksCache[cacheKey]?.let { return it }
        val json = getJson(
            "$DEEZER/artist/$cleanId/top?limit=${limit.coerceIn(1, 50)}"
        ) ?: return emptyList()
        val data = json.optJSONArray("data") ?: return emptyList()
        val tracks = (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val title = item.optString("title", "").trim()
            if (title.isEmpty()) {
                null
            } else {
                val album = item.optJSONObject("album")
                val artwork = listOf("cover_xl", "cover_big", "cover_medium", "cover_small")
                    .mapNotNull { key -> album?.optString(key, "")?.trim() }
                    .firstOrNull { it.isNotEmpty() }
                CommandArtistTrack(
                    title = title,
                    artist = item.optJSONObject("artist")?.optString("name", "").orEmpty().trim(),
                    albumTitle = album?.optString("title", "")?.trim()?.takeIf { it.isNotEmpty() },
                    artworkUrl = artwork,
                    durationMs = item.optLong("duration", 0L).coerceAtLeast(0L) * 1000L
                )
            }
        }
        artistTopTracksCache[cacheKey] = tracks
        return tracks
    }

    private suspend fun findArtist(query: String): ArtistRef? {
        val key = MetadataNormalizer.normalizeName(query)
        artistCache[key]?.let { return it }
        val json = getJson("$DEEZER/search/artist?q=${enc(query)}&limit=5") ?: return null
        val data = json.optJSONArray("data") ?: return null
        val target = MetadataNormalizer.normalizeName(query)
        val best = (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optLong("id", 0L)
            val name = item.optString("name", "").trim()
            if (id <= 0L || name.isEmpty()) {
                null
            } else {
                val image = listOf("picture_xl", "picture_big", "picture_medium")
                    .mapNotNull { field -> item.optString(field, "").trim().takeIf { it.isNotEmpty() } }
                    .firstOrNull()
                val normalized = MetadataNormalizer.normalizeName(name)
                val compact = CommandArtistMatcher.compactNameSimilarity(query, name)
                val score = when {
                    normalized == target -> 4.0
                    compact >= MIN_ARTIST_SIMILARITY -> compact
                    else -> DiscoveryMatch.artistSimilarity(query, name, "")
                }
                Triple(ArtistRef(id.toString(), name, image), score, normalized == target)
            }
        }.maxWithOrNull(
            compareBy<Triple<ArtistRef, Double, Boolean>> { it.second }
                .thenBy { it.third }
        )
        if (best == null || best.second < MIN_ARTIST_SIMILARITY) {
            return null
        }
        val artist = best.first
        artistCache[key] = artist
        return artist
    }

    private fun matchAlbum(
        artist: String,
        wanted: String,
        candidates: List<CommandAlbum>
    ): CommandAlbum? {
        if (candidates.isEmpty()) {
            return null
        }
        val target = MetadataNormalizer.normalizeTitle(wanted)
        val exact = candidates.firstOrNull { candidate ->
            MetadataNormalizer.normalizeTitle(candidate.title) == target
        }
        if (exact != null) {
            return exact
        }
        val contains = candidates.filter { candidate ->
            val title = MetadataNormalizer.normalizeTitle(candidate.title)
            title.contains(target) || target.contains(title)
        }.maxByOrNull { candidate ->
            DiscoveryMatch.titleSimilarity(wanted, candidate.title)
        }
        if (contains != null) {
            return contains
        }
        return candidates
            .filter { candidate ->
                artist.isBlank() ||
                    DiscoveryMatch.artistSimilarity(artist, candidate.artist, candidate.title) >=
                    0.4
            }
            .maxByOrNull { candidate ->
                DiscoveryMatch.titleSimilarity(wanted, candidate.title)
            }
            ?.takeIf { candidate ->
                DiscoveryMatch.titleSimilarity(wanted, candidate.title) >= 0.65
            }
    }

    private fun parseAlbum(item: JSONObject, artistFallback: String): CommandAlbum? {
        val id = item.optLong("id", 0L)
        val title = item.optString("title", "").trim()
        if (id <= 0L || title.isEmpty()) {
            return null
        }
        val artist = item.optJSONObject("artist")?.optString("name", "").orEmpty().trim()
            .takeIf { it.isNotEmpty() }
            ?: artistFallback
        val artwork = listOf("cover_xl", "cover_big", "cover_medium", "cover_small")
            .map { key -> item.optString(key, "").trim() }
            .firstOrNull { it.isNotEmpty() }
        return CommandAlbum(
            id = id.toString(),
            title = title,
            artist = artist,
            releaseDate = item.optString("release_date", "").trim().takeIf { it.isNotEmpty() },
            recordType = item.optString("record_type", "").trim().takeIf { it.isNotEmpty() },
            artworkUrl = artwork,
            trackCount = item.optInt("nb_tracks", 0).takeIf { it > 0 }
        )
    }

    private suspend fun getJson(url: String): JSONObject? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "BangerBin/1.0")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Album catalog HTTP ${response.code}")
            }
            val body = response.body?.string() ?: throw IOException("Album catalog returned no body")
            val json = JSONObject(body)
            if (json.has("error")) {
                val error = json.optJSONObject("error")
                throw IOException(
                    error?.optString("message")?.takeIf { it.isNotBlank() }
                        ?: "Album catalog error"
                )
            }
            json
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private data class ArtistRef(
        val id: String,
        val name: String,
        val imageUrl: String? = null
    )

    companion object {
        const val DEEZER = "https://api.deezer.com"
        private const val MIN_ARTIST_SIMILARITY = 0.82
        private const val MAX_ALBUM_PAGES = 3

        val defaultHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
        }
    }
}
