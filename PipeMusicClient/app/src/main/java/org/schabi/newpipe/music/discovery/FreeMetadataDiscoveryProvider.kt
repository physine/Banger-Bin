package org.schabi.newpipe.music.discovery

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.music.enrichment.executeDeepSeekRequest
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Free metadata discovery through Deezer's public API and Last.fm (when an API key is configured).
 * Repeated responses are cached for twelve hours and requests are paced; candidates are metadata
 * only and are resolved later through the extractor.
 */
class FreeMetadataDiscoveryProvider(
    private val store: DiscoveryStore,
    private val lastfmApiKey: () -> String,
    private val http: OkHttpClient = defaultHttpClient
) : DiscoveryProvider {

    private val throttle = Mutex()
    private var lastRequestAt = 0L

    override suspend fun fetchCandidates(seed: DiscoverySeed): List<TrackCandidate> =
        fetchCandidates(seed, forceRefresh = false)

    suspend fun fetchCandidates(
        seed: DiscoverySeed,
        forceRefresh: Boolean
    ): List<TrackCandidate> {
        val seedLabel = seed.artist?.takeIf { it.isNotBlank() }
            ?: seed.title?.takeIf { it.isNotBlank() }
            ?: "your listening"
        val out = ArrayList<TrackCandidate>()
        out += deezer(seed, seedLabel, forceRefresh)
        out += lastfm(seed, seedLabel, forceRefresh)
        return out.distinctBy { "${it.artist.lowercase(Locale.ROOT)}|${it.title.lowercase(Locale.ROOT)}" }
    }

    private suspend fun deezer(
        seed: DiscoverySeed,
        seedLabel: String,
        forceRefresh: Boolean
    ): List<TrackCandidate> {
        val out = ArrayList<TrackCandidate>()
        val artist = seed.artist?.trim().orEmpty()
        val title = seed.title?.trim().orEmpty()

        if (title.isNotEmpty() && artist.isNotEmpty()) {
            val search = getJson("$DEEZER/search?q=${enc("$artist $title")}&limit=1", forceRefresh)
            val trackId = search?.optJSONArray("data")?.optJSONObject(0)?.optLong("id", 0L)
            if (trackId != null && trackId > 0L) {
                getJson("$DEEZER/track/$trackId/related?limit=5", forceRefresh)
                    ?.optJSONArray("data")
                    ?.let { out += deezerTracks(it, "Deezer · similar to $seedLabel") }
            }
        }

        if (artist.isNotEmpty()) {
            val search = getJson("$DEEZER/search/artist?q=${enc(artist)}&limit=1", forceRefresh)
            val artistId = search?.optJSONArray("data")?.optJSONObject(0)?.optLong("id", 0L)
            if (artistId != null && artistId > 0L) {
                val related = getJson("$DEEZER/artist/$artistId/related?limit=3", forceRefresh)
                    ?.optJSONArray("data")
                related?.let { artists ->
                    for (index in 0 until minOf(artists.length(), 2)) {
                        val relatedArtist = artists.optJSONObject(index) ?: continue
                        val id = relatedArtist.optLong("id", 0L)
                        val name = relatedArtist.optString("name", "").trim()
                        if (id > 0L) {
                            getJson("$DEEZER/artist/$id/top?limit=2", forceRefresh)
                                ?.optJSONArray("data")
                                ?.let { tracks ->
                                    out += deezerTracks(
                                        tracks,
                                        "Deezer · like ${name.ifEmpty { "a related artist" }}"
                                    )
                                }
                        }
                    }
                }
            }
        }

        getJson("$DEEZER/chart/0/tracks?limit=5", forceRefresh)
            ?.optJSONArray("data")
            ?.let { out += deezerTracks(it, "Deezer chart") }
        return out
    }

    private fun deezerTracks(array: JSONArray, reason: String): List<TrackCandidate> {
        val out = ArrayList<TrackCandidate>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val title = item.optString("title", "").trim()
            val artist = item.optJSONObject("artist")?.optString("name", "").orEmpty().trim()
            if (title.isEmpty() || artist.isEmpty()) {
                continue
            }
            val cover = item.optJSONObject("album")?.optString("cover_medium", "")
                ?.takeIf { it.isNotBlank() }
            out += TrackCandidate(
                title = title,
                artist = artist,
                durationHintSec = item.optLong("duration", 0L).takeIf { it > 0L },
                source = DiscoverySource.DEEZER,
                queryOrUrl = "$artist $title",
                artworkUrl = cover,
                reasonLabel = reason,
                confidence = 0.72f
            )
        }
        return out
    }

    private suspend fun lastfm(
        seed: DiscoverySeed,
        seedLabel: String,
        forceRefresh: Boolean
    ): List<TrackCandidate> {
        val apiKey = lastfmApiKey().trim()
        if (apiKey.isEmpty()) {
            return emptyList()
        }
        val out = ArrayList<TrackCandidate>()
        val artist = seed.artist?.trim().orEmpty()
        val title = seed.title?.trim().orEmpty()
        val genre = seed.genres.firstOrNull { it.isNotBlank() }?.trim()

        if (artist.isNotEmpty() && title.isNotEmpty()) {
            val similar = getJson(
                lastfmUrl(
                    apiKey = apiKey,
                    method = "track.getSimilar",
                    params = "artist=${enc(artist)}&track=${enc(title)}&limit=5"
                ),
                forceRefresh
            )?.optJSONObject("similartracks")?.optJSONArray("track")
            out += lastfmTracks(similar, "Last.fm · similar to $seedLabel")
        }

        if (artist.isNotEmpty()) {
            val related = getJson(
                lastfmUrl(
                    apiKey = apiKey,
                    method = "artist.getSimilar",
                    params = "artist=${enc(artist)}&limit=3"
                ),
                forceRefresh
            )?.optJSONObject("similarartists")?.optJSONArray("artist")
            if (related != null) {
                for (index in 0 until minOf(related.length(), 2)) {
                    val item = related.optJSONObject(index) ?: continue
                    val name = item.optString("name", "").trim()
                    if (name.isEmpty()) {
                        continue
                    }
                    val tracks = getJson(
                        lastfmUrl(
                            apiKey = apiKey,
                            method = "artist.getTopTracks",
                            params = "artist=${enc(name)}&limit=2"
                        ),
                        forceRefresh
                    )?.optJSONObject("toptracks")?.optJSONArray("track")
                    out += lastfmTracks(tracks, "Last.fm · like $name")
                }
            }
        }

        if (!genre.isNullOrEmpty()) {
            val top = getJson(
                lastfmUrl(
                    apiKey = apiKey,
                    method = "tag.getTopTracks",
                    params = "tag=${enc(genre)}&limit=5"
                ),
                forceRefresh
            )?.optJSONObject("toptracks")?.optJSONArray("track")
            out += lastfmTracks(top, "Last.fm · $genre top tracks")
        }
        return out
    }

    private fun lastfmTracks(array: JSONArray?, reason: String): List<TrackCandidate> {
        if (array == null) {
            return emptyList()
        }
        val out = ArrayList<TrackCandidate>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val title = item.optString("name", "").trim()
            val artist = item.optJSONObject("artist")?.optString("name", "").orEmpty().trim()
            if (title.isEmpty() || artist.isEmpty()) {
                continue
            }
            out += TrackCandidate(
                title = title,
                artist = artist,
                durationHintSec = item.optLong("duration", 0L).takeIf { it > 0L },
                source = DiscoverySource.LASTFM,
                queryOrUrl = "$artist $title",
                artworkUrl = null,
                reasonLabel = reason,
                confidence = 0.68f
            )
        }
        return out
    }

    private suspend fun getJson(
        url: String,
        forceRefresh: Boolean = false
    ): JSONObject? {
        if (!forceRefresh) {
            store.getCached(CACHE_PREFIX + url, CACHE_TTL_MS)?.let { cached ->
                runCatching { JSONObject(cached) }.getOrNull()?.let { return it }
            }
        }
        throttleRequest()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        return try {
            executeDeepSeekRequest(http, request).use { response ->
                if (!response.isSuccessful) {
                    return null
                }
                val body = response.body?.string() ?: return null
                val json = JSONObject(body)
                if (json.has("error")) {
                    return null
                }
                store.putCached(CACHE_PREFIX + url, body)
                json
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            null
        } catch (error: Exception) {
            null
        }
    }

    private suspend fun throttleRequest() {
        throttle.withLock {
            val now = SystemClock.elapsedRealtime()
            val wait = REQUEST_INTERVAL_MS - (now - lastRequestAt)
            if (wait > 0L) {
                delay(wait)
            }
            lastRequestAt = SystemClock.elapsedRealtime()
        }
    }

    private fun lastfmUrl(apiKey: String, method: String, params: String): String =
        "$LASTFM_API?method=$method&api_key=${enc(apiKey)}&format=json&$params"

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        const val DEEZER = "https://api.deezer.com"
        const val LASTFM_API = "https://ws.audioscrobbler.com/2.0/"
        const val CACHE_PREFIX = "meta:"
        const val CACHE_TTL_MS = 12L * 60L * 60L * 1000L
        const val REQUEST_INTERVAL_MS = 260L

        val defaultHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
        }
    }
}
