package org.schabi.newpipe.music.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        PlayHistoryEntity::class,
        SearchHistoryEntity::class,
        LocalFolderEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class MusicDatabase : RoomDatabase() {

    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun historyDao(): HistoryDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun localFolderDao(): LocalFolderDao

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

        fun getInstance(context: Context): MusicDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MusicDatabase::class.java,
                    DATABASE_NAME
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
    }
}
