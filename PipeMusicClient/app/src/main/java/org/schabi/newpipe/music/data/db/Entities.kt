package org.schabi.newpipe.music.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

const val TRACK_TYPE_LOCAL = 0
const val TRACK_TYPE_STREAM = 1

const val DOWNLOAD_NONE = 0
const val DOWNLOAD_QUEUED = 1
const val DOWNLOADING = 2
const val DOWNLOAD_COMPLETED = 3
const val DOWNLOAD_FAILED = 4

/**
 * One playable song. Local files and streamed songs share this table so that playlists,
 * favourites and the play queue can mix both kinds transparently.
 */
@Entity(
    tableName = "music_tracks",
    indices = [
        Index(value = ["identity"], unique = true),
        Index("lastPlayedAt"),
        Index("addedAt"),
        Index("isFavorite"),
        Index("downloadState"),
        Index("treeUri"),
        Index("albumId"),
        Index("canonicalAudioFileId"),
        Index("needsEnrichment")
    ]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identity: String,
    val type: Int,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    /** Local artwork file path, or an online artwork URL for streamed songs. */
    val artworkUri: String? = null,
    /** Absolute local file path when the song is available offline. */
    val mediaUri: String? = null,
    /** Canonical page URL of the remote song. */
    val remoteUrl: String? = null,
    val serviceId: Int = 0,
    val thumbnailUrl: String? = null,
    /** SAF document uri used for de-duplicating imports. */
    val sourceUri: String? = null,
    val mimeType: String? = null,
    val fileSize: Long = 0,
    val downloadState: Int = DOWNLOAD_NONE,
    val downloadProgress: Int = 0,
    val downloadError: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0,
    val playCount: Int = 0,
    val isFavorite: Boolean = false,
    /** SAF tree root this local file was indexed from; null for single files and streams. */
    val treeUri: String? = null,
    /** Folder path inside the tree, relative to its root, using `/` as separator. */
    val relativePath: String? = null,
    /** Display name of the scanned root folder. */
    val rootName: String? = null,
    /** Bitrate in bits per second, either from tags or estimated from size and duration. */
    @ColumnInfo(defaultValue = "0") val bitrateBps: Int = 0,
    /** The document was not seen during the last complete scan of its tree. */
    @ColumnInfo(defaultValue = "0") val isMissing: Boolean = false,
    /** Last modified time of the source document when it was indexed. */
    @ColumnInfo(defaultValue = "0") val sourceModifiedAt: Long = 0,
    /** Scan token of the last scan that saw this file, used to mark removed files. */
    @ColumnInfo(defaultValue = "0") val lastScannedAt: Long = 0,
    /** Normalized [AlbumEntity] for [album]; null when no album metadata is known. */
    val albumId: Long? = null,
    /** Local lyrics file or lyrics provider URI. */
    val lyricsUri: String? = null,
    /** The chosen canonical physical audio file; playback uses this when present. */
    val canonicalAudioFileId: Long? = null,
    /** Confidence of the normalized metadata in the 0..1 range. */
    @ColumnInfo(defaultValue = "0") val metadataConfidence: Float = 0f,
    /** Creation time of the logical track (kept through merges and rescans). */
    @ColumnInfo(defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    /** Last metadata or library update time. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Source title exactly as supplied by the service or file tag, before any cleaning. */
    @ColumnInfo(defaultValue = "''") val rawTitle: String = "",
    /** DeepSeek-cleaned display title; null until the track has been enriched. */
    val cleanTitle: String? = null,
    /** Primary artist extracted by DeepSeek; null until enriched. */
    val primaryArtistName: String? = null,
    /** Uploader, channel or label associated with the source. */
    val uploaderOrLabel: String? = null,
    /** Release year inferred by DeepSeek when confident. */
    val year: Int? = null,
    /** Canonical version tags (slowed, remix, live...) serialized as a JSON array. */
    @ColumnInfo(defaultValue = "'[]'") val versionTagsJson: String = "[]",
    /** Track-level provenance of the last automatic metadata enrichment. */
    val metadataSource: MetadataSource? = null,
    /** Time of the last successful DeepSeek enrichment; 0 when never enriched. */
    @ColumnInfo(defaultValue = "0") val enrichedAt: Long = 0,
    /** A human should review the enrichment (low confidence or invalid output). */
    @ColumnInfo(defaultValue = "0") val needsReview: Boolean = false,
    /** True while the track is waiting for DeepSeek metadata enrichment. */
    @ColumnInfo(defaultValue = "1") val needsEnrichment: Boolean = true
)

/**
 * A user-granted SAF tree that is scanned in place. The tree permission itself lives in the
 * system's persisted URI grants; only display metadata is stored here.
 */
@Entity(tableName = "music_local_folders")
data class LocalFolderEntity(
    @PrimaryKey val treeUri: String,
    val name: String,
    val addedAt: Long = System.currentTimeMillis(),
    val lastScannedAt: Long = 0
)

@Entity(
    tableName = "music_playlists",
    indices = [Index(value = ["remoteKey"], unique = true)]
)
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Canonical identity of a linked remote playlist; null for ordinary local playlists. */
    val remoteKey: String? = null,
    val remoteServiceId: Int? = null,
    val remoteUrl: String? = null,
    /** Last remote title seen, so a manual local rename can be preserved during sync. */
    val remoteName: String? = null,
    /** Time of the last successful remote refresh; 0 for playlists that are not linked. */
    @ColumnInfo(defaultValue = "0") val lastSyncedAt: Long = 0,
    /** Optional explicit cover URI for the playlist. */
    val coverUri: String? = null,
    /** Smart playlists resolve their tracks from [rulesJson] at query time. */
    @ColumnInfo(defaultValue = "0") val isSmart: Boolean = false,
    /** JSON rules for a smart playlist; null for ordinary playlists. */
    val rulesJson: String? = null
)

@Entity(
    tableName = "music_playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    indices = [Index("playlistId"), Index("trackId")]
)
data class PlaylistTrackEntity(
    val playlistId: Long,
    val trackId: Long,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis(),
    /** True when this membership came from the linked remote playlist and must be refreshed. */
    @ColumnInfo(defaultValue = "0") val remoteManaged: Boolean = false,
    /** Optional actor that added this membership (local user, sync, linked playlist). */
    val addedBy: String? = null
)

@Entity(tableName = "music_play_history", indices = [Index("playedAt"), Index("trackId")])
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val playedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "music_search_history",
    indices = [Index(value = ["query", "serviceId"], unique = true)]
)
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val query: String,
    val serviceId: Int,
    val createdAt: Long = System.currentTimeMillis()
)

/** Projection used by the playlist grid, including its song count and a cover candidate. */
data class PlaylistWithCount(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val trackCount: Int,
    val coverUrl: String?,
    /** Non-null when the playlist mirrors a remote playlist. */
    val remoteKey: String? = null,
    val remoteName: String? = null,
    val lastSyncedAt: Long = 0
)

/** One playlist membership row (or an empty playlist) as watched by the sync scheduler. */
data class PlaylistSyncRow(
    val playlistId: Long,
    val name: String,
    val trackId: Long?,
    val position: Int?
)

data class LibraryStats(
    val trackCount: Int,
    val totalDurationMs: Long,
    val totalBytes: Long
)
