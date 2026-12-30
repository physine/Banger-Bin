package org.schabi.newpipe.music.data.library

import org.schabi.newpipe.music.data.db.ArtistEntity
import org.schabi.newpipe.music.data.db.ArtistRole
import org.schabi.newpipe.music.data.db.AudioFileEntity
import org.schabi.newpipe.music.data.db.GenreEntity
import org.schabi.newpipe.music.data.db.GenreWithCountRow
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.TrackArtistEntity
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.db.TrackGenreEntity
import org.schabi.newpipe.music.data.db.TrackStatsEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import java.util.Locale

/**
 * Read-side queries for the normalized library. Snapshot queries assemble a consistent view from
 * the normalized tables; sorting/grouping is pure Kotlin so it is easy to unit-test and reuse.
 */
class LibraryQueryRepository(private val db: MusicDatabase) {

    private val trackDao = db.trackDao()
    private val audioFileDao = db.audioFileDao()
    private val artistDao = db.artistDao()
    private val trackArtistDao = db.trackArtistDao()
    private val genreDao = db.genreDao()
    private val trackGenreDao = db.trackGenreDao()
    private val albumDao = db.albumDao()
    private val trackStatsDao = db.trackStatsDao()
    private val playlistDao = db.playlistDao()
    private val audioFiles = AudioFileRepository(db)

    private data class Snapshot(
        val tracks: List<TrackEntity>,
        val audioByTrack: Map<Long, List<AudioFileEntity>>,
        val artists: List<ArtistEntity>,
        val trackArtists: List<TrackArtistEntity>,
        val genres: List<GenreEntity>,
        val trackGenres: List<TrackGenreEntity>,
        val statsByTrack: Map<Long, TrackStatsEntity>,
        val memberships: Map<Long, Int>
    )

    private suspend fun snapshot(): Snapshot = Snapshot(
        tracks = trackDao.getAll(),
        audioByTrack = audioFileDao.getAll().groupBy { it.trackId },
        artists = artistDao.getAll(),
        trackArtists = trackArtistDao.getAll(),
        genres = genreDao.getAll(),
        trackGenres = trackGenreDao.getAll(),
        statsByTrack = trackStatsDao.getAll().associateBy { it.trackId },
        memberships = playlistDao.membershipCounts().associate { it.trackId to it.playlistCount }
    )

    private fun Snapshot.songs(): List<LibrarySong> {
        val artistById = artists.associateBy { it.artistId }
        val genreById = genres.associateBy { it.genreId }
        val artistsByTrack = trackArtists.groupBy { it.trackId }
        val genresByTrack = trackGenres.groupBy { it.trackId }
        return tracks.map { track ->
            val files = audioByTrack[track.id].orEmpty()
            val canonical = track.canonicalAudioFileId
                ?.let { id -> files.firstOrNull { it.audioFileId == id } }
                ?.takeIf { !it.isQuarantined && !it.isUnavailable }
                ?: audioFiles.pickBest(files, track)
            LibrarySong(
                track = track,
                artists = artistsByTrack[track.id].orEmpty().mapNotNull { artistById[it.artistId] },
                genres = genresByTrack[track.id].orEmpty().mapNotNull { genreById[it.genreId] },
                canonicalAudioFile = canonical,
                stats = statsByTrack[track.id],
                playlistCount = memberships[track.id] ?: 0
            )
        }
    }

    suspend fun listSongs(
        sort: SongSort = SongSort.TITLE,
        descending: Boolean = false,
        artistId: Long? = null,
        genreId: Long? = null
    ): List<LibrarySong> {
        val snapshot = snapshot()
        val all = snapshot.songs()
        val artistTrackIds = if (artistId == null) {
            null
        } else {
            snapshot.trackArtists.asSequence()
                .filter { it.artistId == artistId }
                .map { it.trackId }
                .toSet()
        }
        val genreTrackIds = if (genreId == null) {
            null
        } else {
            snapshot.trackGenres.asSequence()
                .filter { it.genreId == genreId }
                .map { it.trackId }
                .toSet()
        }
        return all.asSequence()
            .filter { song ->
                (artistTrackIds == null || song.track.id in artistTrackIds) &&
                    (genreTrackIds == null || song.track.id in genreTrackIds)
            }
            .sortedWith(comparator(sort, descending))
            .toList()
    }

    suspend fun songsByArtist(
        artistId: Long,
        sort: SongSort = SongSort.TITLE,
        descending: Boolean = false
    ): List<LibrarySong> = listSongs(sort, descending, artistId = artistId)

    suspend fun songsByGenre(
        genreId: Long,
        sort: SongSort = SongSort.TITLE,
        descending: Boolean = false
    ): List<LibrarySong> = listSongs(sort, descending, genreId = genreId)

    suspend fun artists(): List<ArtistSummary> =
        artistDao.getWithCounts().filter { it.trackCount > 0 }.map {
            ArtistSummary(
                artistId = it.artistId,
                name = it.name,
                artworkUri = it.artworkUri,
                trackCount = it.trackCount,
                totalDurationMs = it.totalDurationMs
            )
        }

    suspend fun genres(): List<GenreSummary> =
        sortGenresByListening(genreDao.getWithCounts().filter { it.trackCount > 0 }).map {
            GenreSummary(
                genreId = it.genreId,
                name = it.name,
                colorHex = it.colorHex,
                trackCount = it.trackCount,
                totalDurationMs = it.totalDurationMs,
                playCount = it.playCount
            )
        }

    fun observeArtists(): Flow<List<ArtistSummary>> =
        db.invalidationTracker
            .createFlow("music_artists", "music_track_artists", "music_tracks")
            .mapLatest { artists() }
            .distinctUntilChanged()

    fun observeGenres(): Flow<List<GenreSummary>> =
        db.invalidationTracker
            .createFlow(
                "music_genres",
                "music_track_genres",
                "music_tracks",
                "music_track_stats"
            )
            .mapLatest { genres() }
            .distinctUntilChanged()

    fun observeArtistDetail(artistId: Long): Flow<ArtistDetail?> =
        observeLibraryTables()
            .mapLatest { artistDetail(artistId) }
            .distinctUntilChanged()

    fun observeGenreDetail(genreId: Long): Flow<GenreDetail?> =
        observeLibraryTables()
            .mapLatest { genreDetail(genreId) }
            .distinctUntilChanged()

    fun observeTrackGenreNames(trackId: Long): Flow<List<String>> =
        db.invalidationTracker
            .createFlow("music_track_genres", "music_genres", "music_tracks")
            .mapLatest { genreDao.namesForTrack(trackId) }
            .distinctUntilChanged()

    fun observeGenreNamesByTrack(): Flow<Map<Long, List<String>>> =
        db.invalidationTracker
            .createFlow("music_track_genres", "music_genres", "music_tracks")
            .mapLatest {
                genreDao.getAllGenreNames().groupBy({ it.trackId }, { it.name })
            }
            .distinctUntilChanged()

    private fun observeLibraryTables(): Flow<Set<String>> =
        db.invalidationTracker.createFlow(
            "music_tracks",
            "music_audio_files",
            "music_artists",
            "music_track_artists",
            "music_genres",
            "music_track_genres",
            "music_albums",
            "music_track_stats"
        )

    suspend fun groupByArtist(
        sort: SongSort = SongSort.TITLE,
        descending: Boolean = false
    ): List<SongGroup> {
        val snapshot = snapshot()
        val all = snapshot.songs()
        val comparator = comparator(sort, descending)
        return snapshot.artists.mapNotNull { artist ->
            val tracks = all.asSequence()
                .filter { song -> song.artists.any { it.artistId == artist.artistId } }
                .sortedWith(comparator)
                .toList()
            if (tracks.isEmpty()) {
                null
            } else {
                SongGroup(artist.artistId, artist.name, tracks)
            }
        }.sortedBy { it.title.lowercase(Locale.ROOT) }
    }

    suspend fun groupByGenre(
        sort: SongSort = SongSort.TITLE,
        descending: Boolean = false
    ): List<SongGroup> {
        val snapshot = snapshot()
        val all = snapshot.songs()
        val comparator = comparator(sort, descending)
        return snapshot.genres.mapNotNull { genre ->
            val tracks = all.asSequence()
                .filter { song -> song.genres.any { it.genreId == genre.genreId } }
                .sortedWith(comparator)
                .toList()
            if (tracks.isEmpty()) {
                null
            } else {
                SongGroup(genre.genreId, genre.name, tracks)
            }
        }.sortedBy { it.title.lowercase(Locale.ROOT) }
    }

    /** Finds a library artist by display name, used after an artist tap from the full player. */
    suspend fun artistIdByName(name: String): Long? {
        val target = MetadataNormalizer.normalizeName(name)
        if (target.isEmpty()) {
            return null
        }
        val artists = artistDao.getAll()
        return artists.firstOrNull {
            MetadataNormalizer.normalizeName(it.name) == target
        }?.artistId ?: artists.firstOrNull { artist ->
            val candidate = MetadataNormalizer.normalizeName(artist.name)
            candidate.isNotEmpty() && (candidate.contains(target) || target.contains(candidate))
        }?.artistId
    }

    suspend fun albumDetail(albumId: Long): AlbumDetail? {
        val album = albumDao.getById(albumId) ?: return null
        val snapshot = snapshot()
        val artistName = album.artistId
            ?.let { id -> snapshot.artists.firstOrNull { it.artistId == id }?.name }
            .orEmpty()
        val tracks = snapshot.songs()
            .filter { it.track.albumId == albumId }
            .sortedWith(comparator(SongSort.TITLE, descending = false))
        return AlbumDetail(
            albumId = album.albumId,
            title = album.title,
            artist = artistName,
            year = album.year,
            artworkUri = album.artworkUri,
            tracks = tracks
        )
    }

    suspend fun artistDetail(artistId: Long): ArtistDetail? {
        val snapshot = snapshot()
        val artist = snapshot.artists.firstOrNull { it.artistId == artistId } ?: return null
        val all = snapshot.songs().sortedWith(comparator(SongSort.TITLE, descending = false))
        val links = snapshot.trackArtists.filter { it.artistId == artistId }
        val primaryIds = links.filter { it.role == ArtistRole.PRIMARY }.map { it.trackId }.toSet()
        val featuredIds = links.filter { it.role == ArtistRole.FEATURED }.map { it.trackId }.toSet()
        val albums = snapshot.albumDaoWithCounts(artistId)
        return ArtistDetail(
            artist = artist,
            tracks = all.filter { it.track.id in primaryIds },
            albums = albums,
            featuredTracks = all.filter { it.track.id in featuredIds }
        )
    }

    suspend fun genreDetail(genreId: Long): GenreDetail? {
        val snapshot = snapshot()
        val genre = snapshot.genres.firstOrNull { it.genreId == genreId } ?: return null
        val all = snapshot.songs().sortedWith(comparator(SongSort.TITLE, descending = false))
        val artistById = snapshot.artists.associateBy { it.artistId }
        val topArtists = genreDao.topArtists(genreId).mapNotNull { row ->
            val artist = artistById[row.artistId] ?: return@mapNotNull null
            ArtistSummary(
                artistId = artist.artistId,
                name = artist.name,
                artworkUri = artist.artworkUri,
                trackCount = row.trackCount,
                totalDurationMs = row.totalDurationMs
            )
        }
        return GenreDetail(
            genre = genre,
            tracks = all.filter { song -> song.genres.any { it.genreId == genreId } },
            topArtists = topArtists,
            albums = genreDao.albums(genreId)
                .filter { it.trackCount > 0 }
                .map {
                    AlbumSummary(it.albumId, it.title, it.year, it.artworkUri, it.trackCount)
                }
        )
    }

    private suspend fun Snapshot.albumDaoWithCounts(artistId: Long): List<AlbumSummary> =
        albumDao.getWithCountsByArtist(artistId)
            .filter { it.trackCount > 0 }
            .map {
                AlbumSummary(it.albumId, it.title, it.year, it.artworkUri, it.trackCount)
            }

    private fun comparator(sort: SongSort, descending: Boolean): Comparator<LibrarySong> {
        val ascending = when (sort) {
            SongSort.TITLE -> compareBy<LibrarySong> { it.track.title.lowercase(Locale.ROOT) }
                .thenBy { it.track.artist.lowercase(Locale.ROOT) }
            SongSort.ARTIST -> compareBy<LibrarySong> { it.track.artist.lowercase(Locale.ROOT) }
                .thenBy { it.track.title.lowercase(Locale.ROOT) }
            SongSort.ALBUM -> compareBy<LibrarySong> { it.track.album.lowercase(Locale.ROOT) }
                .thenBy { it.track.title.lowercase(Locale.ROOT) }
            SongSort.GENRE -> compareBy<LibrarySong> {
                it.genres.firstOrNull()?.name?.lowercase(Locale.ROOT).orEmpty()
            }.thenBy { it.track.title.lowercase(Locale.ROOT) }
            SongSort.DATE_ADDED -> compareBy<LibrarySong> {
                if (it.track.addedAt > 0) it.track.addedAt else it.track.createdAt
            }
            SongSort.DURATION -> compareBy<LibrarySong> { it.track.durationMs }
            SongSort.PLAY_COUNT -> compareBy<LibrarySong> {
                it.stats?.playCount ?: it.track.playCount
            }
            SongSort.QUALITY -> compareBy<LibrarySong> {
                it.canonicalAudioFile?.qualityScore ?: -1.0
            }
        }
        return if (descending) ascending.reversed() else ascending
    }
}

/** Most-listened genres first; equal listening counts fall back to case-insensitive name. */
internal fun sortGenresByListening(rows: List<GenreWithCountRow>): List<GenreWithCountRow> =
    rows.sortedWith(
        compareByDescending<GenreWithCountRow> { it.playCount }
            .thenBy { it.name.lowercase(Locale.ROOT) }
    )
