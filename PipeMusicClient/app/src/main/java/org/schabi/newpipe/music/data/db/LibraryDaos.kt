package org.schabi.newpipe.music.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

data class ArtistWithCountRow(
    val artistId: Long,
    val name: String,
    val artworkUri: String?,
    val trackCount: Int,
    val totalDurationMs: Long
)

data class GenreWithCountRow(
    val genreId: Long,
    val name: String,
    val colorHex: String?,
    val trackCount: Int,
    val totalDurationMs: Long,
    /** Sum of the play counts of all songs in the genre. */
    val playCount: Long = 0
)

data class AlbumWithCountRow(
    val albumId: Long,
    val title: String,
    val year: Int?,
    val artworkUri: String?,
    val trackCount: Int
)

data class ArtistCountRow(
    val artistId: Long,
    val name: String,
    val trackCount: Int,
    val totalDurationMs: Long
)

data class TrackMembershipRow(
    val trackId: Long,
    val playlistCount: Int
)

data class TrackGenreNameRow(
    val trackId: Long,
    val name: String
)

@Dao
interface AudioFileDao {

    @Insert
    suspend fun insert(file: AudioFileEntity): Long

    @Update
    suspend fun update(file: AudioFileEntity)

    @Query("SELECT * FROM music_audio_files WHERE audioFileId = :audioFileId")
    suspend fun getById(audioFileId: Long): AudioFileEntity?

    @Query("SELECT * FROM music_audio_files WHERE trackId = :trackId ORDER BY audioFileId ASC")
    suspend fun getForTrack(trackId: Long): List<AudioFileEntity>

    @Query("SELECT * FROM music_audio_files")
    suspend fun getAll(): List<AudioFileEntity>

    @Query("SELECT COUNT(*) FROM music_audio_files")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM music_audio_files WHERE trackId = :trackId")
    suspend fun countForTrack(trackId: Long): Int

    @Query("SELECT COUNT(*) FROM music_audio_files WHERE trackId = :trackId AND isQuarantined = 0")
    suspend fun countActiveForTrack(trackId: Long): Int

    @Query(
        "SELECT COALESCE(SUM(fileSizeBytes), 0) FROM music_audio_files " +
            "WHERE isQuarantined = 0 AND isUnavailable = 0"
    )
    suspend fun totalActiveBytes(): Long

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM music_audio_files WHERE isQuarantined = 1")
    suspend fun totalQuarantinedBytes(): Long

    @Query(
        "UPDATE music_audio_files SET isUnavailable = :unavailable " +
            "WHERE audioFileId = :audioFileId"
    )
    suspend fun setUnavailable(audioFileId: Long, unavailable: Boolean)

    @Query(
        "UPDATE music_audio_files SET isQuarantined = :quarantined " +
            "WHERE audioFileId = :audioFileId"
    )
    suspend fun setQuarantined(audioFileId: Long, quarantined: Boolean)

    @Query(
        "UPDATE music_audio_files SET isUnavailable = 0, " +
            "sha256 = COALESCE(:sha256, sha256), " +
            "acousticFingerprint = COALESCE(:fingerprint, acousticFingerprint), " +
            "lastVerifiedAt = :verifiedAt WHERE audioFileId = :audioFileId"
    )
    suspend fun markVerified(
        audioFileId: Long,
        sha256: String?,
        fingerprint: String?,
        verifiedAt: Long
    )

    @Query(
        "SELECT * FROM music_audio_files WHERE isUnavailable = 0 AND isQuarantined = 0 " +
            "AND acousticFingerprint IS NULL ORDER BY audioFileId ASC LIMIT :limit"
    )
    suspend fun getUnfingerprinted(limit: Int): List<AudioFileEntity>

    @Query("DELETE FROM music_audio_files WHERE audioFileId = :audioFileId")
    suspend fun deleteById(audioFileId: Long)

    @Query("DELETE FROM music_audio_files WHERE trackId = :trackId")
    suspend fun deleteForTrack(trackId: Long)
}

@Dao
interface ArtistDao {

    @Insert
    suspend fun insert(artist: ArtistEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(artist: ArtistEntity): Long

    @Query("SELECT * FROM music_artists WHERE artistId = :artistId")
    suspend fun getById(artistId: Long): ArtistEntity?

    @Query("SELECT * FROM music_artists WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun findByNormalizedName(normalizedName: String): ArtistEntity?

    @Query("SELECT * FROM music_artists ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<ArtistEntity>

    @Query(
        "SELECT a.artistId AS artistId, a.name AS name, a.artworkUri AS artworkUri, " +
            "COUNT(DISTINCT ta.trackId) AS trackCount, " +
            "COALESCE(SUM(t.durationMs), 0) AS totalDurationMs " +
            "FROM music_artists a " +
            "LEFT JOIN music_track_artists ta ON ta.artistId = a.artistId " +
            "LEFT JOIN music_tracks t ON t.id = ta.trackId " +
            "GROUP BY a.artistId ORDER BY a.name COLLATE NOCASE ASC"
    )
    suspend fun getWithCounts(): List<ArtistWithCountRow>
}

@Dao
interface TrackArtistDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(link: TrackArtistEntity): Long

    @Update
    suspend fun update(link: TrackArtistEntity)

    @Query("SELECT * FROM music_track_artists WHERE trackId = :trackId ORDER BY position ASC")
    suspend fun forTrack(trackId: Long): List<TrackArtistEntity>

    @Query("SELECT * FROM music_track_artists")
    suspend fun getAll(): List<TrackArtistEntity>

    @Query(
        "SELECT trackId FROM music_track_artists WHERE artistId = :artistId AND role = :role"
    )
    suspend fun trackIdsForArtist(artistId: Long, role: ArtistRole): List<Long>

    @Query("DELETE FROM music_track_artists WHERE trackId = :trackId")
    suspend fun deleteForTrack(trackId: Long)

    @Query("DELETE FROM music_track_artists WHERE trackId = :trackId AND artistId = :artistId")
    suspend fun delete(trackId: Long, artistId: Long)
}

@Dao
interface GenreDao {

    @Insert
    suspend fun insert(genre: GenreEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(genre: GenreEntity): Long

    @Query("SELECT * FROM music_genres WHERE genreId = :genreId")
    suspend fun getById(genreId: Long): GenreEntity?

    @Query("SELECT * FROM music_genres WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun findByNormalizedName(normalizedName: String): GenreEntity?

    @Query("SELECT * FROM music_genres ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<GenreEntity>

    @Query(
        "SELECT g.genreId AS genreId, g.name AS name, g.colorHex AS colorHex, " +
            "COUNT(DISTINCT tg.trackId) AS trackCount, " +
            "COALESCE(SUM(t.durationMs), 0) AS totalDurationMs, " +
            "COALESCE(SUM(COALESCE(s.playCount, t.playCount, 0)), 0) AS playCount " +
            "FROM music_genres g " +
            "LEFT JOIN music_track_genres tg ON tg.genreId = g.genreId " +
            "LEFT JOIN music_tracks t ON t.id = tg.trackId " +
            "LEFT JOIN music_track_stats s ON s.trackId = tg.trackId " +
            "GROUP BY g.genreId ORDER BY g.name COLLATE NOCASE ASC"
    )
    suspend fun getWithCounts(): List<GenreWithCountRow>

    @Query(
        "SELECT a.artistId AS artistId, a.name AS name, " +
            "COUNT(DISTINCT ta.trackId) AS trackCount, " +
            "COALESCE(SUM(t.durationMs), 0) AS totalDurationMs " +
            "FROM music_track_artists ta " +
            "INNER JOIN music_artists a ON a.artistId = ta.artistId " +
            "INNER JOIN music_track_genres tg ON tg.trackId = ta.trackId " +
            "LEFT JOIN music_tracks t ON t.id = ta.trackId " +
            "WHERE tg.genreId = :genreId " +
            "GROUP BY a.artistId ORDER BY trackCount DESC, a.name COLLATE NOCASE ASC LIMIT :limit"
    )
    suspend fun topArtists(genreId: Long, limit: Int = 5): List<ArtistCountRow>

    @Query(
        "SELECT al.albumId AS albumId, al.title AS title, al.year AS year, " +
            "al.artworkUri AS artworkUri, COUNT(DISTINCT t.id) AS trackCount " +
            "FROM music_albums al " +
            "INNER JOIN music_tracks t ON t.albumId = al.albumId " +
            "INNER JOIN music_track_genres tg ON tg.trackId = t.id " +
            "WHERE tg.genreId = :genreId " +
            "GROUP BY al.albumId ORDER BY al.title COLLATE NOCASE ASC"
    )
    suspend fun albums(genreId: Long): List<AlbumWithCountRow>

    @Query(
        "SELECT g.name FROM music_genres g " +
            "INNER JOIN music_track_genres tg ON tg.genreId = g.genreId " +
            "WHERE tg.trackId = :trackId ORDER BY g.name COLLATE NOCASE ASC"
    )
    suspend fun namesForTrack(trackId: Long): List<String>

    @Query(
        "SELECT tg.trackId AS trackId, g.name AS name FROM music_track_genres tg " +
            "INNER JOIN music_genres g ON g.genreId = tg.genreId " +
            "ORDER BY tg.trackId ASC, g.name COLLATE NOCASE ASC"
    )
    suspend fun getAllGenreNames(): List<TrackGenreNameRow>
}

@Dao
interface TrackGenreDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(link: TrackGenreEntity): Long

    @Update
    suspend fun update(link: TrackGenreEntity)

    @Query("SELECT * FROM music_track_genres WHERE trackId = :trackId ORDER BY confidence DESC")
    suspend fun forTrack(trackId: Long): List<TrackGenreEntity>

    @Query("SELECT * FROM music_track_genres")
    suspend fun getAll(): List<TrackGenreEntity>

    @Query("DELETE FROM music_track_genres WHERE trackId = :trackId")
    suspend fun deleteForTrack(trackId: Long)
}

@Dao
interface AlbumDao {

    @Insert
    suspend fun insert(album: AlbumEntity): Long

    @Query("SELECT * FROM music_albums WHERE albumId = :albumId")
    suspend fun getById(albumId: Long): AlbumEntity?

    @Query(
        "SELECT * FROM music_albums WHERE title = :title COLLATE NOCASE " +
            "AND artistId IS :artistId LIMIT 1"
    )
    suspend fun find(title: String, artistId: Long?): AlbumEntity?

    @Query("SELECT * FROM music_albums WHERE albumId IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<AlbumEntity>

    @Query(
        "SELECT * FROM music_albums WHERE artistId = :artistId ORDER BY title COLLATE NOCASE ASC"
    )
    suspend fun getByArtist(artistId: Long): List<AlbumEntity>

    @Query(
        "SELECT al.albumId AS albumId, al.title AS title, al.year AS year, " +
            "al.artworkUri AS artworkUri, COUNT(DISTINCT t.id) AS trackCount " +
            "FROM music_albums al LEFT JOIN music_tracks t ON t.albumId = al.albumId " +
            "WHERE al.artistId = :artistId " +
            "GROUP BY al.albumId ORDER BY al.title COLLATE NOCASE ASC"
    )
    suspend fun getWithCountsByArtist(artistId: Long): List<AlbumWithCountRow>

    @Query("SELECT * FROM music_albums ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAll(): List<AlbumEntity>
}

@Dao
interface TrackStatsDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stats: TrackStatsEntity)

    @Query("SELECT * FROM music_track_stats WHERE trackId = :trackId")
    suspend fun get(trackId: Long): TrackStatsEntity?

    @Query("SELECT * FROM music_track_stats")
    suspend fun getAll(): List<TrackStatsEntity>

    @Query("DELETE FROM music_track_stats WHERE trackId = :trackId")
    suspend fun delete(trackId: Long)
}

@Dao
interface MetadataProvenanceDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(provenance: MetadataProvenanceEntity): Long

    @Query("SELECT * FROM music_metadata_provenance WHERE trackId = :trackId")
    suspend fun forTrack(trackId: Long): List<MetadataProvenanceEntity>

    @Query(
        "SELECT * FROM music_metadata_provenance " +
            "WHERE trackId = :trackId AND fieldName = :fieldName LIMIT 1"
    )
    suspend fun get(trackId: Long, fieldName: String): MetadataProvenanceEntity?

    @Query("DELETE FROM music_metadata_provenance WHERE trackId = :trackId")
    suspend fun deleteForTrack(trackId: Long)
}

@Dao
interface MetadataEnrichmentCacheDao {

    @Query("SELECT * FROM metadata_enrichment_cache WHERE inputHash = :inputHash")
    suspend fun get(inputHash: String): MetadataEnrichmentCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: MetadataEnrichmentCacheEntity)

    @Query("DELETE FROM metadata_enrichment_cache WHERE inputHash = :inputHash")
    suspend fun delete(inputHash: String)

    @Query("DELETE FROM metadata_enrichment_cache")
    suspend fun clear()
}

@Dao
interface DuplicateCandidateDao {

    @Insert
    suspend fun insert(candidate: DuplicateCandidateEntity): Long

    @Query("SELECT * FROM music_duplicate_candidates ORDER BY createdAt DESC")
    suspend fun getAll(): List<DuplicateCandidateEntity>

    @Query("SELECT * FROM music_duplicate_candidates WHERE status = 'PENDING' ORDER BY createdAt DESC")
    suspend fun getPending(): List<DuplicateCandidateEntity>

    @Query("SELECT * FROM music_duplicate_candidates WHERE trackIdA = :trackId OR trackIdB = :trackId")
    suspend fun forTrack(trackId: Long): List<DuplicateCandidateEntity>

    @Query("UPDATE music_duplicate_candidates SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: DuplicateStatus)

    @Query(
        "UPDATE music_duplicate_candidates SET status = 'MERGED' " +
            "WHERE trackIdA = :trackId OR trackIdB = :trackId"
    )
    suspend fun markMergedForTrack(trackId: Long)

    @Query("DELETE FROM music_duplicate_candidates WHERE id = :id")
    suspend fun delete(id: Long)
}
