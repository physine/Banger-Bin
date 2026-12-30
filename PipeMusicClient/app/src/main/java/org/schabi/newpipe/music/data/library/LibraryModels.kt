package org.schabi.newpipe.music.data.library

import org.schabi.newpipe.music.data.db.AlbumEntity
import org.schabi.newpipe.music.data.db.ArtistEntity
import org.schabi.newpipe.music.data.db.AudioFileEntity
import org.schabi.newpipe.music.data.db.GenreEntity
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.db.TrackStatsEntity

enum class SongSort { TITLE, ARTIST, ALBUM, GENRE, DATE_ADDED, DURATION, PLAY_COUNT, QUALITY }

/** A logical track joined with its normalized metadata, canonical file and playlists count. */
data class LibrarySong(
    val track: TrackEntity,
    val artists: List<ArtistEntity>,
    val genres: List<GenreEntity>,
    val canonicalAudioFile: AudioFileEntity?,
    val stats: TrackStatsEntity?,
    val playlistCount: Int
)

data class ArtistSummary(
    val artistId: Long,
    val name: String,
    val artworkUri: String?,
    val trackCount: Int,
    val totalDurationMs: Long
)

data class GenreSummary(
    val genreId: Long,
    val name: String,
    val colorHex: String?,
    val trackCount: Int,
    val totalDurationMs: Long,
    /** Total plays of every song attached to this genre; drives the genre-list order. */
    val playCount: Long = 0
)

data class AlbumSummary(
    val albumId: Long,
    val title: String,
    val year: Int?,
    val artworkUri: String?,
    val trackCount: Int
)

data class ArtistDetail(
    val artist: ArtistEntity,
    val tracks: List<LibrarySong>,
    val albums: List<AlbumSummary>,
    val featuredTracks: List<LibrarySong>
)

data class AlbumDetail(
    val albumId: Long,
    val title: String,
    val artist: String,
    val year: Int?,
    val artworkUri: String?,
    val tracks: List<LibrarySong>
)

data class GenreDetail(
    val genre: GenreEntity,
    val tracks: List<LibrarySong>,
    val topArtists: List<ArtistSummary>,
    val albums: List<AlbumSummary>
)

/** A named group used by the library's Artist/Genre browse modes. */
data class SongGroup(
    val key: Long,
    val title: String,
    val tracks: List<LibrarySong>
)

/** Primary and featured credits together, in that order and without duplicate tracks. */
val ArtistDetail.allTracks: List<LibrarySong>
    get() = (tracks + featuredTracks).distinctBy { it.track.id }
