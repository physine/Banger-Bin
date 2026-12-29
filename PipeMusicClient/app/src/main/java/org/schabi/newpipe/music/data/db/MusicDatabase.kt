package org.schabi.newpipe.music.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        AudioFileEntity::class,
        ArtistEntity::class,
        TrackArtistEntity::class,
        GenreEntity::class,
        TrackGenreEntity::class,
        AlbumEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        PlayHistoryEntity::class,
        TrackStatsEntity::class,
        DuplicateCandidateEntity::class,
        MetadataProvenanceEntity::class,
        MetadataEnrichmentCacheEntity::class,
        SearchHistoryEntity::class,
        LocalFolderEntity::class,
        CommandHistoryEntity::class
    ],
    version = 6,
    exportSchema = true
)
@TypeConverters(MusicTypeConverters::class)
abstract class MusicDatabase : RoomDatabase() {

    abstract fun trackDao(): TrackDao
    abstract fun audioFileDao(): AudioFileDao
    abstract fun artistDao(): ArtistDao
    abstract fun trackArtistDao(): TrackArtistDao
    abstract fun genreDao(): GenreDao
    abstract fun trackGenreDao(): TrackGenreDao
    abstract fun albumDao(): AlbumDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun historyDao(): HistoryDao
    abstract fun trackStatsDao(): TrackStatsDao
    abstract fun metadataProvenanceDao(): MetadataProvenanceDao
    abstract fun metadataEnrichmentCacheDao(): MetadataEnrichmentCacheDao
    abstract fun duplicateCandidateDao(): DuplicateCandidateDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun localFolderDao(): LocalFolderDao
    abstract fun commandHistoryDao(): CommandHistoryDao

    companion object {
        private const val DATABASE_NAME = "pipemusic.db"

        @Volatile
        private var instance: MusicDatabase? = null

        /**
         * Adds the in-place scan index columns to tracks and the table of scanned SAF roots.
         * Existing rows keep working: their old app-private media paths are still read as files
         * and all new numeric columns default to zero / false.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE music_tracks ADD COLUMN treeUri TEXT")
                db.execSQL("ALTER TABLE music_tracks ADD COLUMN relativePath TEXT")
                db.execSQL("ALTER TABLE music_tracks ADD COLUMN rootName TEXT")
                db.execSQL(
                    "ALTER TABLE music_tracks ADD COLUMN bitrateBps INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE music_tracks ADD COLUMN isMissing INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE music_tracks ADD COLUMN sourceModifiedAt INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE music_tracks ADD COLUMN lastScannedAt INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_music_tracks_treeUri` " +
                        "ON `music_tracks` (`treeUri`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `music_local_folders` (" +
                        "`treeUri` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`addedAt` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`treeUri`))"
                )
            }
        }

        /**
         * Adds the remote-link fields to playlists and marks membership rows that came from a
         * linked remote playlist. Existing playlists are ordinary local playlists (remoteKey NULL,
         * remoteManaged 0), so no user data changes meaning.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE music_playlists ADD COLUMN remoteKey TEXT")
                db.execSQL("ALTER TABLE music_playlists ADD COLUMN remoteServiceId INTEGER")
                db.execSQL("ALTER TABLE music_playlists ADD COLUMN remoteUrl TEXT")
                db.execSQL("ALTER TABLE music_playlists ADD COLUMN remoteName TEXT")
                db.execSQL(
                    "ALTER TABLE music_playlists ADD COLUMN lastSyncedAt INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_music_playlists_remoteKey` " +
                        "ON `music_playlists` (`remoteKey`)"
                )
                db.execSQL(
                    "ALTER TABLE music_playlist_tracks ADD COLUMN " +
                        "remoteManaged INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /** Normalized tracks, audio files, artists, genres, albums and duplicate metadata. */
        val MIGRATION_3_4: Migration = MusicMigrations.MIGRATION_3_4

        /** DeepSeek enrichment columns and the metadata enrichment cache. */
        val MIGRATION_4_5: Migration = MusicMigrations.MIGRATION_4_5

        /** Command history for the in-app text/voice command engine. */
        val MIGRATION_5_6: Migration = MusicMigrations.MIGRATION_5_6

        /** Keeps the normalized stats table in sync with legacy writes to `music_tracks`. */
        val TRACK_STATS_CALLBACK: RoomDatabase.Callback = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                MusicMigrations.createTrackStatsTriggers(db)
            }
        }

        fun getInstance(context: Context): MusicDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MusicDatabase::class.java,
                    DATABASE_NAME
                ).addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6
                )
                    .addCallback(TRACK_STATS_CALLBACK)
                    .build()
                    .also { instance = it }
            }
    }
}
