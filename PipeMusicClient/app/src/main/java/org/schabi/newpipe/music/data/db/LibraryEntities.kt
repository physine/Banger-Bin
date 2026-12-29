package org.schabi.newpipe.music.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import org.schabi.newpipe.music.quality.PlaybackSource

/** The role an [ArtistEntity] plays on a track. */
enum class ArtistRole { PRIMARY, FEATURED }

/** Where a genre assignment came from; manual edits outrank derived genres. */
enum class GenreSource { EMBEDDED, EXTRACTOR, FILENAME, ML_PREDICTED, MANUAL, DEEPSEEK }

/** Why a pair of tracks was proposed as duplicates. */
enum class MatchReason { FINGERPRINT_EXACT, EMBEDDING_NEAR, METADATA_ONLY }

/** Lifecycle of a duplicate candidate. */
enum class DuplicateStatus { PENDING, KEEP_BOTH, MERGED, IGNORED }

/**
 * Provenance of a single metadata field. The precedence values drive
 * [org.schabi.newpipe.music.data.library.TrackRepository.mergeTracks]; manual edits outrank every
 * automatic source and DeepSeek-cleaned metadata outranks local tags, extractors and ML guesses.
 */
enum class MetadataSource(val precedence: Int) {
    MANUAL(6),
    DEEPSEEK(5),
    EMBEDDED(4),
    EXTRACTOR(3),
    FILENAME(2),
    ML_PREDICTED(1)
}

/**
 * One physical audio file. Multiple [TrackEntity] rows never share a file; instead a single
 * logical track owns its alternative files while playlists only reference the track.
 *
 * `source` reuses [PlaybackSource], whose first entries exactly match the listening-quality
 * priority in [PlaybackSource.defaultPriority] and carries the existing extractor service mapping.
 */
@Entity(
    tableName = "music_audio_files",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId"), Index("sha256")]
)
data class AudioFileEntity(
    @PrimaryKey(autoGenerate = true) val audioFileId: Long = 0,
    val trackId: Long,
    /** App-private path, file URI or SAF document URI of the physical file. */
    val uri: String,
    /** Relative path inside the organized library tree, when available. */
    val relativePath: String? = null,
    val source: PlaybackSource,
    val codec: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val channels: Int? = null,
    val fileSizeBytes: Long = 0,
    val isLossless: Boolean = false,
    val sha256: String? = null,
    /** Encoded acoustic landmark list (sorted text hashes). */
    val acousticFingerprint: String? = null,
    val durationMs: Long = 0,
    val qualityScore: Double = 0.0,
    val lastVerifiedAt: Long? = null,
    /** The file could not be read or verified; the track and its playlists stay intact. */
    val isUnavailable: Boolean = false,
    /** The file lost a duplicate merge and is waiting for quarantine cleanup. */
    val isQuarantined: Boolean = false,
    /** MIME type of the physical file, kept so the legacy player fields can be mirrored exactly. */
    val mimeType: String? = null
)

/** Normalized artist metadata. */
@Entity(
    tableName = "music_artists",
    indices = [Index(value = ["normalizedName"], unique = true)]
)
data class ArtistEntity(
    @PrimaryKey(autoGenerate = true) val artistId: Long = 0,
    val name: String,
    val normalizedName: String,
    val artworkUri: String? = null
)

/** Many-to-many track/artist relation with the artist's role. */
@Entity(
    tableName = "music_track_artists",
    primaryKeys = ["trackId", "artistId"],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ArtistEntity::class,
            parentColumns = ["artistId"],
            childColumns = ["artistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("artistId")]
)
data class TrackArtistEntity(
    val trackId: Long,
    val artistId: Long,
    val role: ArtistRole = ArtistRole.PRIMARY,
    val position: Int = 0
)

/** Normalized genre metadata. */
@Entity(
    tableName = "music_genres",
    indices = [Index(value = ["normalizedName"], unique = true)]
)
data class GenreEntity(
    @PrimaryKey(autoGenerate = true) val genreId: Long = 0,
    val name: String,
    val normalizedName: String,
    val colorHex: String? = null
)

/** Many-to-many track/genre relation with provenance and confidence. */
@Entity(
    tableName = "music_track_genres",
    primaryKeys = ["trackId", "genreId"],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = GenreEntity::class,
            parentColumns = ["genreId"],
            childColumns = ["genreId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("genreId")]
)
data class TrackGenreEntity(
    val trackId: Long,
    val genreId: Long,
    val source: GenreSource,
    val confidence: Float
)

/** Album metadata. A track points at one album through [TrackEntity.albumId]. */
@Entity(
    tableName = "music_albums",
    foreignKeys = [
        ForeignKey(
            entity = ArtistEntity::class,
            parentColumns = ["artistId"],
            childColumns = ["artistId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("artistId"), Index("title")]
)
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val albumId: Long = 0,
    val title: String,
    val artistId: Long? = null,
    val year: Int? = null,
    val artworkUri: String? = null
)

/** Normalized play statistics and favourite flag for a track. */
@Entity(
    tableName = "music_track_stats",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class TrackStatsEntity(
    @PrimaryKey val trackId: Long,
    val playCount: Int = 0,
    val lastPlayedAt: Long? = null,
    val liked: Boolean = false,
    val skipCount: Int = 0
)

/** A pair of tracks proposed by the (later) fingerprint or metadata pre-filter. */
@Entity(
    tableName = "music_duplicate_candidates",
    // trackIdA/B are intentionally not foreign keys: a MERGED candidate stays as an audit row
    // after the duplicate Track row is removed.
    indices = [Index("trackIdA"), Index("trackIdB"), Index("status")]
)
data class DuplicateCandidateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackIdA: Long,
    val trackIdB: Long,
    val similarityScore: Float,
    val matchReason: MatchReason,
    val status: DuplicateStatus = DuplicateStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis()
)

/** Which source supplied a metadata field and how confident it is. */
@Entity(
    tableName = "music_metadata_provenance",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["trackId", "fieldName"], unique = true)]
)
data class MetadataProvenanceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val fieldName: String,
    val source: MetadataSource,
    val confidence: Float = 0f,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Per-input DeepSeek result cache. The hash covers the text metadata sent to the API, so the same
 * input is never charged twice. The raw result JSON is kept so validation can be improved without
 * another API call.
 */
@Entity(tableName = "metadata_enrichment_cache")
data class MetadataEnrichmentCacheEntity(
    @PrimaryKey val inputHash: String,
    val responseJson: String,
    val modelUsed: String,
    val createdAt: Long
)
