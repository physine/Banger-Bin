package org.schabi.newpipe.music.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {

    @Query("SELECT * FROM music_tracks ORDER BY title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM music_tracks")
    suspend fun getAll(): List<TrackEntity>

    @Query("SELECT * FROM music_tracks WHERE type = 0 ORDER BY title COLLATE NOCASE ASC")
    fun observeLocal(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM music_tracks WHERE downloadState = 3 ORDER BY addedAt DESC")
    fun observeDownloaded(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM music_tracks WHERE isFavorite = 1 ORDER BY title COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM music_tracks WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun observeRecentlyPlayed(limit: Int): Flow<List<TrackEntity>>

    @Query(
        "SELECT * FROM music_tracks WHERE (type = 0 AND isMissing = 0) OR downloadState = 3 " +
            "ORDER BY addedAt DESC LIMIT :limit"
    )
    fun observeRecentlyAdded(limit: Int): Flow<List<TrackEntity>>

    @Query("SELECT * FROM music_tracks WHERE id = :id")
    fun observeById(id: Long): Flow<TrackEntity?>

    @Query("SELECT * FROM music_tracks WHERE isFavorite = 1 ORDER BY title COLLATE NOCASE ASC")
    suspend fun getFavorites(): List<TrackEntity>

    /** Favourite ids only, so that download progress updates are filtered out cheaply. */
    @Query("SELECT id FROM music_tracks WHERE isFavorite = 1 ORDER BY id")
    fun observeFavoriteIds(): Flow<List<Long>>

    @Query("SELECT * FROM music_tracks WHERE id = :id")
    suspend fun getById(id: Long): TrackEntity?

    @Query("SELECT * FROM music_tracks WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<TrackEntity>

    /** Rows the UI still considers queued or downloading, for startup reconciliation. */
    @Query("SELECT * FROM music_tracks WHERE downloadState IN (1, 2) ORDER BY id")
    suspend fun getActiveDownloads(): List<TrackEntity>

    @Query("SELECT * FROM music_tracks WHERE identity = :identity LIMIT 1")
    suspend fun findByIdentity(identity: String): TrackEntity?

    /**
     * Tracks waiting for DeepSeek metadata enrichment, in stable id order. Tracks marked fully
     * manual are excluded. Paging by [lastId] prevents a missing API result from being retried in
     * the same worker run.
     */
    @Query(
        "SELECT * FROM music_tracks WHERE needsEnrichment = 1 " +
            "AND (metadataSource IS NULL OR metadataSource != 'MANUAL') " +
            "AND id > :lastId ORDER BY id ASC LIMIT :limit"
    )
    suspend fun getTracksNeedingEnrichmentAfter(lastId: Long, limit: Int): List<TrackEntity>

    @Query(
        "SELECT COUNT(*) FROM music_tracks WHERE needsEnrichment = 1 " +
            "AND (metadataSource IS NULL OR metadataSource != 'MANUAL')"
    )
    fun observeNeedsEnrichmentCount(): Flow<Int>

    @Query("UPDATE music_tracks SET needsEnrichment = 0 WHERE id = :id")
    suspend fun markEnrichmentDone(id: Long)

    @Query("SELECT * FROM music_tracks WHERE serviceId = :serviceId AND remoteUrl = :url LIMIT 1")
    suspend fun findRemote(serviceId: Int, url: String): TrackEntity?

    @Query("SELECT * FROM music_tracks WHERE sourceUri = :sourceUri LIMIT 1")
    suspend fun findBySourceUri(sourceUri: String): TrackEntity?

    /** Local tracks whose indexed file came from [treeUri]. */
    @Query("SELECT * FROM music_tracks WHERE type = 0 AND treeUri = :treeUri")
    suspend fun getLocalByTree(treeUri: String): List<TrackEntity>

    /** Records that an unchanged file was seen in a scan and clears its missing mark. */
    @Query(
        "UPDATE music_tracks SET isMissing = 0, lastScannedAt = :scanToken " +
            "WHERE id = :id"
    )
    suspend fun markLocalSeen(id: Long, scanToken: Long)

    /**
     * After a complete scan, files from this tree that were not seen in it are unavailable.
     * The rows are kept so playlists, favourites and play statistics survive a later rescan.
     */
    @Query(
        "UPDATE music_tracks SET isMissing = 1 WHERE type = 0 AND treeUri = :treeUri " +
            "AND lastScannedAt < :scanToken"
    )
    suspend fun markLocalMissing(treeUri: String, scanToken: Long): Int

    @Query(
        "SELECT * FROM music_tracks WHERE title LIKE '%' || :query || '%' " +
            "OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%' " +
            "ORDER BY title COLLATE NOCASE ASC"
    )
    fun search(query: String): Flow<List<TrackEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(track: TrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tracks: List<TrackEntity>)

    @Update
    suspend fun update(track: TrackEntity)

    @Query("UPDATE music_tracks SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE music_tracks SET isFavorite = :favorite WHERE id IN (:ids)")
    suspend fun setFavorites(ids: List<Long>, favorite: Boolean)

    @Query(
        "UPDATE music_tracks SET lastPlayedAt = :time, playCount = playCount + 1 " +
            "WHERE id = :id"
    )
    suspend fun markPlayed(id: Long, time: Long)

    @Query(
        "UPDATE music_tracks SET downloadState = :state, downloadProgress = :progress, " +
            "downloadError = :error WHERE id = :id"
    )
    suspend fun updateDownloadState(id: Long, state: Int, progress: Int, error: String?)

    @Query(
        "UPDATE music_tracks SET downloadState = 3, downloadProgress = 100, " +
            "downloadError = NULL, mediaUri = :path, fileSize = :size, mimeType = :mime, " +
            "bitrateBps = :bitrateBps, artworkUri = COALESCE(:artwork, artworkUri) WHERE id = :id"
    )
    suspend fun completeDownload(
        id: Long,
        path: String,
        size: Long,
        mime: String?,
        artwork: String?,
        bitrateBps: Int
    )

    @Query("SELECT id FROM music_tracks")
    suspend fun allIds(): List<Long>

    @Query("UPDATE music_tracks SET lastPlayedAt = 0, playCount = 0")
    suspend fun resetPlayStats()

    @Query("DELETE FROM music_tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query(
        "SELECT COUNT(*) AS trackCount, COALESCE(SUM(durationMs), 0) AS totalDurationMs, " +
            "COALESCE(SUM(fileSize), 0) AS totalBytes FROM music_tracks " +
            "WHERE (type = 0 AND isMissing = 0) OR downloadState = 3"
    )
    fun observeStats(): Flow<LibraryStats>
}

@Dao
interface LocalFolderDao {

    @Query("SELECT * FROM music_local_folders ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<LocalFolderEntity>>

    @Query("SELECT * FROM music_local_folders WHERE treeUri = :treeUri LIMIT 1")
    suspend fun get(treeUri: String): LocalFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: LocalFolderEntity)

    @Query("UPDATE music_local_folders SET lastScannedAt = :scanToken WHERE treeUri = :treeUri")
    suspend fun setLastScanned(treeUri: String, scanToken: Long)

    @Query("DELETE FROM music_local_folders WHERE treeUri = :treeUri")
    suspend fun delete(treeUri: String)
}

@Dao
interface PlaylistDao {

    @Query(
        "SELECT p.id, p.name, p.createdAt, p.updatedAt, COUNT(pt.trackId) AS trackCount, " +
            "(SELECT t.artworkUri FROM music_playlist_tracks pt2 " +
            " INNER JOIN music_tracks t ON t.id = pt2.trackId " +
            " WHERE pt2.playlistId = p.id ORDER BY pt2.position LIMIT 1) AS coverUrl, " +
            "p.remoteKey AS remoteKey, p.remoteName AS remoteName, " +
            "p.lastSyncedAt AS lastSyncedAt " +
            "FROM music_playlists p " +
            "LEFT JOIN music_playlist_tracks pt ON pt.playlistId = p.id " +
            "GROUP BY p.id ORDER BY p.updatedAt DESC"
    )
    fun observeAllWithCount(): Flow<List<PlaylistWithCount>>

    @Query(
        "SELECT p.id, p.name, p.createdAt, p.updatedAt, COUNT(pt.trackId) AS trackCount, " +
            "(SELECT t.artworkUri FROM music_playlist_tracks pt2 " +
            " INNER JOIN music_tracks t ON t.id = pt2.trackId " +
            " WHERE pt2.playlistId = p.id ORDER BY pt2.position LIMIT 1) AS coverUrl, " +
            "p.remoteKey AS remoteKey, p.remoteName AS remoteName, " +
            "p.lastSyncedAt AS lastSyncedAt " +
            "FROM music_playlists p " +
            "LEFT JOIN music_playlist_tracks pt ON pt.playlistId = p.id " +
            "GROUP BY p.id ORDER BY p.updatedAt DESC"
    )
    suspend fun getAllWithCountAsList(): List<PlaylistWithCount>

    @Query("SELECT * FROM music_playlists WHERE id = :id")
    fun observeById(id: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM music_playlists WHERE id = :id")
    suspend fun getById(id: Long): PlaylistEntity?

    @Query("SELECT * FROM music_playlists WHERE remoteKey = :remoteKey LIMIT 1")
    suspend fun findByRemoteKey(remoteKey: String): PlaylistEntity?

    @Query("SELECT * FROM music_playlists WHERE remoteKey IS NOT NULL ORDER BY id ASC")
    suspend fun getLinked(): List<PlaylistEntity>

    @Query("SELECT * FROM music_playlists ORDER BY createdAt ASC")
    suspend fun getAll(): List<PlaylistEntity>

    @Query("SELECT * FROM music_playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun entries(playlistId: Long): List<PlaylistTrackEntity>

    @Query("SELECT * FROM music_playlist_tracks WHERE trackId = :trackId ORDER BY playlistId, position")
    suspend fun entriesForTrack(trackId: Long): List<PlaylistTrackEntity>

    @Query(
        "SELECT * FROM music_playlist_tracks " +
            "WHERE playlistId = :playlistId AND trackId = :trackId LIMIT 1"
    )
    suspend fun entry(playlistId: Long, trackId: Long): PlaylistTrackEntity?

    @Query("SELECT COUNT(*) FROM music_playlist_tracks WHERE trackId = :trackId")
    suspend fun countMemberships(trackId: Long): Int

    @Query("SELECT COUNT(*) FROM music_playlist_tracks")
    suspend fun countAllEntries(): Int

    @Query(
        "SELECT trackId AS trackId, COUNT(*) AS playlistCount " +
            "FROM music_playlist_tracks GROUP BY trackId"
    )
    suspend fun membershipCounts(): List<TrackMembershipRow>

    /**
     * Playlist names and membership without touching the songs table, so that the flow only
     * fires for changes that matter to sync.
     */
    @Query(
        "SELECT p.id AS playlistId, p.name AS name, pt.trackId AS trackId, pt.position AS position " +
            "FROM music_playlists p LEFT JOIN music_playlist_tracks pt ON pt.playlistId = p.id " +
            "ORDER BY p.id, pt.position"
    )
    fun observeSyncRows(): Flow<List<PlaylistSyncRow>>

    @Insert
    suspend fun insert(playlist: PlaylistEntity): Long

    @Update
    suspend fun update(playlist: PlaylistEntity)

    @Query("UPDATE music_playlists SET name = :name, updatedAt = :time WHERE id = :id")
    suspend fun rename(id: Long, name: String, time: Long)

    @Query("UPDATE music_playlists SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long)

    @Query("DELETE FROM music_playlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM music_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearTracks(playlistId: Long)

    @Query(
        "SELECT t.* FROM music_tracks t INNER JOIN music_playlist_tracks pt " +
            "ON t.id = pt.trackId WHERE pt.playlistId = :playlistId ORDER BY pt.position ASC"
    )
    fun observeTracks(playlistId: Long): Flow<List<TrackEntity>>

    @Query(
        "SELECT t.* FROM music_tracks t INNER JOIN music_playlist_tracks pt " +
            "ON t.id = pt.trackId WHERE pt.playlistId = :playlistId ORDER BY pt.position ASC"
    )
    suspend fun getTracks(playlistId: Long): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM music_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun countTracks(playlistId: Long): Int

    @Query(
        "SELECT COALESCE(MAX(position), -1) FROM music_playlist_tracks " +
            "WHERE playlistId = :playlistId"
    )
    suspend fun maxPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrack(entry: PlaylistTrackEntity): Long

    @Query("DELETE FROM music_playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrack(playlistId: Long, trackId: Long)

    @Query("DELETE FROM music_playlist_tracks WHERE trackId = :trackId")
    suspend fun deleteEntriesForTrack(trackId: Long)

    @Query("UPDATE music_playlist_tracks SET position = :position WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun setPosition(playlistId: Long, trackId: Long, position: Int)

    @Query("SELECT trackId FROM music_playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun trackIds(playlistId: Long): List<Long>
}

@Dao
interface HistoryDao {

    @Insert
    suspend fun insert(history: PlayHistoryEntity)

    @Query("SELECT * FROM music_play_history ORDER BY playedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<PlayHistoryEntity>>

    @Query("DELETE FROM music_play_history")
    suspend fun clear()

    @Query("UPDATE music_play_history SET trackId = :keepTrackId WHERE trackId = :duplicateTrackId")
    suspend fun reassignTrack(keepTrackId: Long, duplicateTrackId: Long): Int
}

@Dao
interface SearchHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: SearchHistoryEntity)

    @Query("SELECT * FROM music_search_history ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SearchHistoryEntity>>

    @Query("DELETE FROM music_search_history WHERE query = :query AND serviceId = :serviceId")
    suspend fun delete(query: String, serviceId: Int)

    @Query("DELETE FROM music_search_history")
    suspend fun clear()
}
