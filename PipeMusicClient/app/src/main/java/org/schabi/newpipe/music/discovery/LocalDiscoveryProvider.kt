package org.schabi.newpipe.music.discovery

import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.MetadataNormalizer
import java.util.Locale

/**
 * Offline discovery from Room. It builds 3–5 local Daily Mixes (genre/artist affinity plus
 * forgotten favorites), a "Because you played" row, forgotten gems and radio-seed candidates.
 * Nothing here performs network access or mutates the library.
 */
class LocalDiscoveryProvider(private val db: MusicDatabase) : DiscoveryProvider {

    private data class MixDraft(
        val title: String,
        val tracks: List<TrackEntity>,
        val reason: String
    )

    private data class Affinity(
        val name: String,
        val key: String,
        val plays: Long,
        val tracks: List<TrackEntity>
    )

    override suspend fun fetchCandidates(seed: DiscoverySeed): List<TrackCandidate> {
        val now = System.currentTimeMillis()
        val allTracks = db.trackDao().getAll().filter(::playable)
        if (allTracks.isEmpty()) {
            return emptyList()
        }
        val stats = db.trackStatsDao().getAll().associateBy { it.trackId }
        val genresByTrack = db.genreDao().getAllGenreNames()
            .groupBy({ it.trackId }, { it.name })
        val byId = allTracks.associateBy { it.id }
        fun plays(track: TrackEntity): Long =
            (stats[track.id]?.playCount ?: track.playCount).coerceAtLeast(0).toLong()
        fun lastPlayed(track: TrackEntity): Long =
            stats[track.id]?.lastPlayedAt ?: track.lastPlayedAt.takeIf { it > 0 } ?: 0L
        fun artistOf(track: TrackEntity): String =
            (track.primaryArtistName ?: track.artist).trim()
        fun genreKey(name: String): String = name.trim().lowercase(Locale.ROOT)

        val seedTrack = seed.trackId?.let(byId::get)
            ?: allTracks.maxWithOrNull(
                compareBy<TrackEntity> { lastPlayed(it) }
                    .thenBy { plays(it) }
                    .thenBy { it.addedAt }
            )
        val seedGenres = (seed.genres.takeIf { it.isNotEmpty() }
            ?: seedTrack?.let { genresByTrack[it.id].orEmpty() }
            ?: emptyList())
            .map(::genreKey)
            .filter { it.isNotEmpty() }
            .toSet()
        val seedArtist = seed.artist?.trim()?.takeIf { it.isNotEmpty() }
            ?: seedTrack?.let(::artistOf)?.takeIf { it.isNotEmpty() }
        val seedTitle = seed.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: seedTrack?.title?.takeIf { it.isNotEmpty() }
        val seedLabel = seedArtist ?: seedTitle ?: "your recent listening"

        val genreAffinity = buildGenreAffinities(allTracks, genresByTrack, ::plays)
        val artistAffinity = buildArtistAffinities(allTracks, ::artistOf, ::plays)

        val forgotten = forgottenGems(allTracks, now, ::plays, ::lastPlayed).take(12)
        val forgottenDraft = forgotten.takeIf { it.isNotEmpty() }?.let { tracks ->
            MixDraft(
                title = "Forgotten Gems",
                tracks = tracks,
                reason = "High plays, not heard in 60+ days"
            )
        }

        val genreDrafts = genreAffinity.take(4).map { affinity ->
            MixDraft(
                title = "Daily Mix · ${affinity.name}",
                tracks = affinity.tracks
                    .sortedWith(
                        compareByDescending<TrackEntity> { plays(it) }
                            .thenByDescending { lastPlayed(it) }
                            .thenBy { it.title.lowercase(Locale.ROOT) }
                    )
                    .take(12),
                reason = "${affinity.name} · ${affinity.plays} plays"
            )
        }
        val artistDrafts = artistAffinity.take(2).map { affinity ->
            MixDraft(
                title = "Daily Mix · ${affinity.name}",
                tracks = affinity.tracks
                    .sortedWith(
                        compareByDescending<TrackEntity> { plays(it) }
                            .thenByDescending { lastPlayed(it) }
                            .thenBy { it.title.lowercase(Locale.ROOT) }
                    )
                    .take(12),
                reason = "More ${affinity.name} · ${affinity.plays} plays"
            )
        }

        val selectedMixes = ArrayList<MixDraft>()
        genreDrafts.take(3).forEach { selectedMixes += it }
        if (forgottenDraft != null) {
            selectedMixes += forgottenDraft
        }
        (genreDrafts.drop(3) + artistDrafts).forEach {
            if (selectedMixes.size < 5) {
                selectedMixes += it
            }
        }

        val topPlayed = allTracks
            .sortedWith(
                compareByDescending<TrackEntity> { plays(it) }
                    .thenByDescending { lastPlayed(it) }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )
            .take(12)
        val recentlyAdded = allTracks
            .sortedByDescending { it.addedAt }
            .take(12)
        if (selectedMixes.size < 3) {
            selectedMixes += MixDraft(
                title = "Your Top Plays",
                tracks = topPlayed,
                reason = "Most played in your Bin"
            )
        }
        if (selectedMixes.size < 3) {
            selectedMixes += MixDraft(
                title = "Recently Added",
                tracks = recentlyAdded,
                reason = "Fresh in your Bin"
            )
        }

        val mixedCandidates = ArrayList<TrackCandidate>()
        selectedMixes
            .distinctBy { it.title }
            .filter { it.tracks.isNotEmpty() }
            .take(5)
            .forEach { mix ->
                mix.tracks.forEach { track ->
                    mixedCandidates += trackCandidate(
                        track = track,
                        type = DiscoveryEntryType.DAILY_MIX,
                        reasonLabel = mix.reason,
                        mixTitle = mix.title
                    )
                }
            }

        val similar = if (seedTrack != null) {
            similarLocalTracks(
                seedTrack = seedTrack,
                tracks = allTracks,
                genresByTrack = genresByTrack,
                seedGenres = seedGenres,
                artistOf = ::artistOf,
                plays = ::plays
            )
        } else {
            emptyList()
        }
        val becauseReason = "Because you played $seedLabel"
        val radioReason = "Radio seed · more like $seedLabel"
        val becauseCandidates = similar.take(10).map {
            trackCandidate(
                track = it,
                type = DiscoveryEntryType.BECAUSE_YOU_PLAYED,
                reasonLabel = becauseReason
            )
        }
        val radioCandidates = if (seedTrack != null) {
            similar.take(10).map {
                trackCandidate(
                    track = it,
                    type = DiscoveryEntryType.RADIO_SEED,
                    reasonLabel = radioReason
                )
            }
        } else {
            emptyList()
        }
        val forgottenCandidates = forgotten.map {
            trackCandidate(
                track = it,
                type = DiscoveryEntryType.FORGOTTEN_GEM,
                reasonLabel = "Forgotten gem · ${plays(it)} plays"
            )
        }

        return mixedCandidates + becauseCandidates + radioCandidates + forgottenCandidates
    }

    private fun trackCandidate(
        track: TrackEntity,
        type: DiscoveryEntryType,
        reasonLabel: String,
        mixTitle: String? = null
    ): TrackCandidate = TrackCandidate(
        title = track.title.ifBlank { track.rawTitle },
        artist = (track.primaryArtistName ?: track.artist).ifBlank { "Unknown artist" },
        durationHintSec = (track.durationMs / 1000).takeIf { it > 0 },
        source = DiscoverySource.LOCAL,
        queryOrUrl = track.remoteUrl ?: track.mediaUri ?: track.sourceUri ?: "",
        artworkUrl = track.artworkUri ?: track.thumbnailUrl,
        reasonLabel = reasonLabel,
        confidence = 1f,
        type = type,
        mixTitle = mixTitle,
        localTrackId = track.id
    )

    private fun playable(track: TrackEntity): Boolean {
        if (track.type == TRACK_TYPE_LOCAL && track.isMissing) {
            return false
        }
        return !track.remoteUrl.isNullOrBlank() ||
            !track.mediaUri.isNullOrBlank() ||
            !track.sourceUri.isNullOrBlank()
    }

    private fun buildGenreAffinities(
        tracks: List<TrackEntity>,
        genresByTrack: Map<Long, List<String>>,
        plays: (TrackEntity) -> Long
    ): List<Affinity> {
        val byKey = LinkedHashMap<String, MutableList<TrackEntity>>()
        val names = HashMap<String, String>()
        tracks.forEach { track ->
            val seen = HashSet<String>()
            genresByTrack[track.id].orEmpty().forEach { raw ->
                val name = raw.trim()
                val key = name.lowercase(Locale.ROOT)
                if (name.isNotEmpty() && key !in seen) {
                    seen.add(key)
                    names.putIfAbsent(key, name)
                    byKey.getOrPut(key) { ArrayList() }.add(track)
                }
            }
        }
        return byKey.map { (key, genreTracks) ->
            val distinctTracks = genreTracks.distinctBy { it.id }
            Affinity(
                name = names[key] ?: key,
                key = key,
                plays = distinctTracks.sumOf(plays),
                tracks = distinctTracks
            )
        }.sortedWith(
            compareByDescending<Affinity> { it.plays }
                .thenByDescending { it.tracks.size }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    }

    private fun buildArtistAffinities(
        tracks: List<TrackEntity>,
        artistOf: (TrackEntity) -> String,
        plays: (TrackEntity) -> Long
    ): List<Affinity> {
        val byKey = LinkedHashMap<String, MutableList<TrackEntity>>()
        val names = HashMap<String, String>()
        tracks.forEach { track ->
            val name = artistOf(track)
            if (name.isNotEmpty()) {
                val key = MetadataNormalizer.normalizeName(name)
                names.putIfAbsent(key, name)
                byKey.getOrPut(key) { ArrayList() }.add(track)
            }
        }
        return byKey.map { (key, artistTracks) ->
            Affinity(
                name = names[key] ?: key,
                key = key,
                plays = artistTracks.sumOf(plays),
                tracks = artistTracks
            )
        }.sortedWith(
            compareByDescending<Affinity> { it.plays }
                .thenByDescending { it.tracks.size }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    }

    private fun forgottenGems(
        tracks: List<TrackEntity>,
        now: Long,
        plays: (TrackEntity) -> Long,
        lastPlayed: (TrackEntity) -> Long
    ): List<TrackEntity> {
        val cutoff = now - FORGOTTEN_WINDOW_MS
        val eligible = tracks.filter { track ->
            val count = plays(track)
            val playedAt = lastPlayed(track)
            count > 0 && playedAt in 1..cutoff
        }
        if (eligible.isEmpty()) {
            return emptyList()
        }
        val maxPlays = eligible.maxOf(plays)
        val highPlayThreshold = maxOf(1L, maxPlays / 2L)
        return eligible
            .filter { plays(it) >= highPlayThreshold }
            .sortedWith(
                compareByDescending<TrackEntity> { plays(it) }
                    .thenBy { lastPlayed(it) }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )
            .take(12)
    }

    private fun similarLocalTracks(
        seedTrack: TrackEntity,
        tracks: List<TrackEntity>,
        genresByTrack: Map<Long, List<String>>,
        seedGenres: Set<String>,
        artistOf: (TrackEntity) -> String,
        plays: (TrackEntity) -> Long
    ): List<TrackEntity> {
        val seedArtist = MetadataNormalizer.normalizeName(artistOf(seedTrack))
        return tracks
            .asSequence()
            .filter { it.id != seedTrack.id }
            .map { track ->
                val sharedGenres = genresByTrack[track.id].orEmpty()
                    .map { it.trim().lowercase(Locale.ROOT) }
                    .toSet()
                    .intersect(seedGenres)
                    .size
                val sameArtist = seedArtist.isNotEmpty() &&
                    MetadataNormalizer.normalizeName(artistOf(track)) == seedArtist
                val affinity = sharedGenres * 2 + if (sameArtist) 3 else 0
                track to affinity
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<TrackEntity, Int>> { it.second }
                    .thenByDescending { plays(it.first) }
                    .thenBy { it.first.title.lowercase(Locale.ROOT) }
            )
            .map { it.first }
            .toList()
    }

    private companion object {
        const val FORGOTTEN_WINDOW_MS = 60L * 24L * 60L * 60L * 1000L
    }
}
