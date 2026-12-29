package org.schabi.newpipe.music.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Safe schema upgrades for the normalized library. No step drops user data: existing album,
 * artist and play/statistics columns stay on `music_tracks` as a compatibility mirror while the
 * new normalized tables are backfilled from them.
 */
object MusicMigrations {

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addLibraryColumns(db)
            createLibraryTables(db)
            backfillLibraryMetadata(db)
            backfillAudioFiles(db)
            createTrackStatsTriggers(db)
        }
    }

    /**
     * Adds the DeepSeek enrichment columns, the per-input result cache and the pending-work index.
     * Existing titles become the preserved raw titles, so no metadata is lost and every track is
     * queued for its first enrichment.
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addEnrichmentColumns(db)
            createEnrichmentCache(db)
            db.execSQL(
                "UPDATE `music_tracks` SET `rawTitle` = `title` WHERE `rawTitle` = ''"
            )
        }
    }

    /** Adds the command history table; no existing library rows are touched. */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `command_history` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`rawText` TEXT NOT NULL, `transcriptSource` TEXT NOT NULL, " +
                    "`planJson` TEXT NOT NULL, `executed` INTEGER NOT NULL, " +
                    "`timestamp` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_command_history_timestamp` " +
                    "ON `command_history` (`timestamp`)"
            )
        }
    }

    private fun addEnrichmentColumns(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `music_tracks` ADD COLUMN `rawTitle` TEXT NOT NULL DEFAULT ''"
        )
        db.execSQL("ALTER TABLE `music_tracks` ADD COLUMN `cleanTitle` TEXT")
        db.execSQL("ALTER TABLE `music_tracks` ADD COLUMN `primaryArtistName` TEXT")
        db.execSQL("ALTER TABLE `music_tracks` ADD COLUMN `uploaderOrLabel` TEXT")
        db.execSQL("ALTER TABLE `music_tracks` ADD COLUMN `year` INTEGER")
        db.execSQL(
            "ALTER TABLE `music_tracks` ADD COLUMN `versionTagsJson` TEXT NOT NULL DEFAULT '[]'"
        )
        db.execSQL("ALTER TABLE `music_tracks` ADD COLUMN `metadataSource` TEXT")
        db.execSQL(
            "ALTER TABLE `music_tracks` ADD COLUMN `enrichedAt` INTEGER NOT NULL DEFAULT 0"
        )
        db.execSQL(
            "ALTER TABLE `music_tracks` ADD COLUMN `needsReview` INTEGER NOT NULL DEFAULT 0"
        )
        db.execSQL(
            "ALTER TABLE `music_tracks` ADD COLUMN `needsEnrichment` INTEGER NOT NULL DEFAULT 1"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_tracks_needsEnrichment` " +
                "ON `music_tracks` (`needsEnrichment`)"
        )
    }

    private fun createEnrichmentCache(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `metadata_enrichment_cache` (" +
                "`inputHash` TEXT NOT NULL, `responseJson` TEXT NOT NULL, " +
                "`modelUsed` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`inputHash`))"
        )
    }

    private fun addLibraryColumns(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `music_tracks` ADD COLUMN `albumId` INTEGER")
        db.execSQL("ALTER TABLE `music_tracks` ADD COLUMN `lyricsUri` TEXT")
        db.execSQL("ALTER TABLE `music_tracks` ADD COLUMN `canonicalAudioFileId` INTEGER")
        db.execSQL(
            "ALTER TABLE `music_tracks` ADD COLUMN `metadataConfidence` REAL NOT NULL DEFAULT 0"
        )
        db.execSQL(
            "ALTER TABLE `music_tracks` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0"
        )
        db.execSQL(
            "ALTER TABLE `music_tracks` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_tracks_albumId` " +
                "ON `music_tracks` (`albumId`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_tracks_canonicalAudioFileId` " +
                "ON `music_tracks` (`canonicalAudioFileId`)"
        )
        db.execSQL("ALTER TABLE `music_playlists` ADD COLUMN `coverUri` TEXT")
        db.execSQL(
            "ALTER TABLE `music_playlists` ADD COLUMN `isSmart` INTEGER NOT NULL DEFAULT 0"
        )
        db.execSQL("ALTER TABLE `music_playlists` ADD COLUMN `rulesJson` TEXT")
        db.execSQL("ALTER TABLE `music_playlist_tracks` ADD COLUMN `addedBy` TEXT")
    }

    private fun createLibraryTables(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_artists` (" +
                "`artistId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `normalizedName` TEXT NOT NULL, `artworkUri` TEXT)"
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_music_artists_normalizedName` " +
                "ON `music_artists` (`normalizedName`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_genres` (" +
                "`genreId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `normalizedName` TEXT NOT NULL, `colorHex` TEXT)"
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_music_genres_normalizedName` " +
                "ON `music_genres` (`normalizedName`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_albums` (" +
                "`albumId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, `artistId` INTEGER, `year` INTEGER, `artworkUri` TEXT, " +
                "FOREIGN KEY(`artistId`) REFERENCES `music_artists`(`artistId`) " +
                "ON UPDATE NO ACTION ON DELETE SET NULL)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_albums_artistId` " +
                "ON `music_albums` (`artistId`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_albums_title` ON `music_albums` (`title`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_audio_files` (" +
                "`audioFileId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`trackId` INTEGER NOT NULL, `uri` TEXT NOT NULL, `relativePath` TEXT, " +
                "`source` TEXT NOT NULL, `codec` TEXT, `bitrateKbps` INTEGER, " +
                "`sampleRateHz` INTEGER, `channels` INTEGER, `fileSizeBytes` INTEGER NOT NULL, " +
                "`isLossless` INTEGER NOT NULL, `sha256` TEXT, `acousticFingerprint` TEXT, " +
                "`durationMs` INTEGER NOT NULL, `qualityScore` REAL NOT NULL, " +
                "`lastVerifiedAt` INTEGER, `isUnavailable` INTEGER NOT NULL, " +
                "`isQuarantined` INTEGER NOT NULL, `mimeType` TEXT, " +
                "FOREIGN KEY(`trackId`) REFERENCES `music_tracks`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_audio_files_trackId` " +
                "ON `music_audio_files` (`trackId`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_audio_files_sha256` " +
                "ON `music_audio_files` (`sha256`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_track_artists` (" +
                "`trackId` INTEGER NOT NULL, `artistId` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "PRIMARY KEY(`trackId`, `artistId`), " +
                "FOREIGN KEY(`trackId`) REFERENCES `music_tracks`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`artistId`) REFERENCES `music_artists`(`artistId`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_track_artists_artistId` " +
                "ON `music_track_artists` (`artistId`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_track_genres` (" +
                "`trackId` INTEGER NOT NULL, `genreId` INTEGER NOT NULL, " +
                "`source` TEXT NOT NULL, `confidence` REAL NOT NULL, " +
                "PRIMARY KEY(`trackId`, `genreId`), " +
                "FOREIGN KEY(`trackId`) REFERENCES `music_tracks`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`genreId`) REFERENCES `music_genres`(`genreId`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_track_genres_genreId` " +
                "ON `music_track_genres` (`genreId`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_track_stats` (" +
                "`trackId` INTEGER NOT NULL, `playCount` INTEGER NOT NULL, " +
                "`lastPlayedAt` INTEGER, `liked` INTEGER NOT NULL, " +
                "`skipCount` INTEGER NOT NULL, PRIMARY KEY(`trackId`), " +
                "FOREIGN KEY(`trackId`) REFERENCES `music_tracks`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_metadata_provenance` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`trackId` INTEGER NOT NULL, `fieldName` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, `confidence` REAL NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`trackId`) REFERENCES `music_tracks`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS " +
                "`index_music_metadata_provenance_trackId_fieldName` " +
                "ON `music_metadata_provenance` (`trackId`, `fieldName`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_duplicate_candidates` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`trackIdA` INTEGER NOT NULL, `trackIdB` INTEGER NOT NULL, " +
                "`similarityScore` REAL NOT NULL, `matchReason` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_duplicate_candidates_trackIdA` " +
                "ON `music_duplicate_candidates` (`trackIdA`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_duplicate_candidates_trackIdB` " +
                "ON `music_duplicate_candidates` (`trackIdB`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_duplicate_candidates_status` " +
                "ON `music_duplicate_candidates` (`status`)"
        )
    }

    private fun backfillLibraryMetadata(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE `music_tracks` SET `createdAt` = `addedAt`, `updatedAt` = `addedAt`")
        db.execSQL(
            "UPDATE `music_tracks` SET `metadataConfidence` = " +
                "CASE WHEN `type` = 0 THEN 0.8 ELSE 0.6 END"
        )
        db.execSQL(
            "INSERT OR IGNORE INTO `music_artists` (`name`, `normalizedName`, `artworkUri`) " +
                "SELECT TRIM(`artist`), LOWER(TRIM(`artist`)), MAX(`artworkUri`) " +
                "FROM `music_tracks` WHERE TRIM(`artist`) <> '' " +
                "GROUP BY LOWER(TRIM(`artist`))"
        )
        db.execSQL(
            "INSERT OR IGNORE INTO `music_track_artists` " +
                "(`trackId`, `artistId`, `role`, `position`) " +
                "SELECT t.`id`, a.`artistId`, 'PRIMARY', 0 " +
                "FROM `music_tracks` t INNER JOIN `music_artists` a " +
                "ON a.`normalizedName` = LOWER(TRIM(t.`artist`)) " +
                "WHERE TRIM(t.`artist`) <> ''"
        )
        db.execSQL(
            "INSERT INTO `music_albums` (`title`, `artistId`, `year`, `artworkUri`) " +
                "SELECT TRIM(t.`album`), " +
                "(SELECT a.`artistId` FROM `music_artists` a " +
                "WHERE a.`normalizedName` = LOWER(TRIM(t.`artist`)) LIMIT 1), " +
                "NULL, MAX(t.`artworkUri`) " +
                "FROM `music_tracks` t WHERE TRIM(t.`album`) <> '' " +
                "GROUP BY LOWER(TRIM(t.`album`)), LOWER(TRIM(t.`artist`))"
        )
        db.execSQL(
            "UPDATE `music_tracks` SET `albumId` = (" +
                "SELECT al.`albumId` FROM `music_albums` al " +
                "WHERE LOWER(TRIM(al.`title`)) = LOWER(TRIM(`music_tracks`.`album`)) " +
                "AND al.`artistId` IS (" +
                "SELECT a.`artistId` FROM `music_artists` a " +
                "WHERE a.`normalizedName` = LOWER(TRIM(`music_tracks`.`artist`)) LIMIT 1" +
                ") LIMIT 1) WHERE TRIM(`album`) <> ''"
        )
        db.execSQL(
            "INSERT OR IGNORE INTO `music_track_stats` " +
                "(`trackId`, `playCount`, `lastPlayedAt`, `liked`, `skipCount`) " +
                "SELECT `id`, `playCount`, " +
                "CASE WHEN `lastPlayedAt` > 0 THEN `lastPlayedAt` ELSE NULL END, " +
                "`isFavorite`, 0 FROM `music_tracks`"
        )
        listOf("title", "artist", "album").forEach { field ->
            db.execSQL(
                "INSERT OR IGNORE INTO `music_metadata_provenance` " +
                    "(`trackId`, `fieldName`, `source`, `confidence`, `updatedAt`) " +
                    "SELECT `id`, '$field', " +
                    "CASE WHEN `type` = 0 THEN 'EMBEDDED' ELSE 'EXTRACTOR' END, " +
                    "CASE WHEN `type` = 0 THEN 0.8 ELSE 0.6 END, `addedAt` " +
                    "FROM `music_tracks`"
            )
        }
    }

    private fun backfillAudioFiles(db: SupportSQLiteDatabase) {
        db.execSQL(
            "WITH `source_tracks` AS (" +
                "SELECT t.*, CASE " +
                "WHEN t.`type` = 0 THEN 'LOCAL' " +
                "WHEN t.`serviceId` = 0 THEN 'YOUTUBE' " +
                "WHEN t.`serviceId` = 1 THEN 'SOUNDCLOUD' " +
                "WHEN t.`serviceId` = 4 THEN 'BANDCAMP' " +
                "WHEN t.`serviceId` = 3 THEN 'PEERTUBE' " +
                "WHEN t.`serviceId` = 5 THEN 'BILIBILI' " +
                "WHEN t.`serviceId` = 6 THEN 'NICONICO' " +
                "WHEN t.`serviceId` = 2 THEN 'MEDIA_CCC' " +
                "ELSE 'OTHER' END AS `src`, " +
                "CASE WHEN t.`type` = 0 AND (" +
                "LOWER(COALESCE(t.`mimeType`, '')) LIKE '%flac%' OR " +
                "LOWER(COALESCE(t.`mimeType`, '')) LIKE '%wav%' OR " +
                "LOWER(COALESCE(t.`mimeType`, '')) LIKE '%alac%' OR " +
                "LOWER(COALESCE(t.`mimeType`, '')) LIKE '%aiff%' OR " +
                "LOWER(COALESCE(t.`mediaUri`, '')) LIKE '%.flac' OR " +
                "LOWER(COALESCE(t.`mediaUri`, '')) LIKE '%.wav' OR " +
                "LOWER(COALESCE(t.`mediaUri`, '')) LIKE '%.aiff' OR " +
                "LOWER(COALESCE(t.`mediaUri`, '')) LIKE '%.aif'" +
                ") THEN 1 ELSE 0 END AS `lossless`, " +
                "CASE WHEN t.`bitrateBps` > 0 THEN CAST((t.`bitrateBps` + 500) / 1000 " +
                "AS INTEGER) ELSE NULL END AS `kbps` " +
                "FROM `music_tracks` t " +
                "WHERE t.`mediaUri` IS NOT NULL AND TRIM(t.`mediaUri`) <> '' " +
                "AND (t.`type` = 0 OR t.`downloadState` = 3)" +
                ") INSERT INTO `music_audio_files` (`trackId`, `uri`, `relativePath`, `source`, " +
                "`codec`, `bitrateKbps`, `sampleRateHz`, `channels`, `fileSizeBytes`, " +
                "`isLossless`, `sha256`, `acousticFingerprint`, `durationMs`, `qualityScore`, " +
                "`lastVerifiedAt`, `isUnavailable`, `isQuarantined`, `mimeType`) " +
                "SELECT `id`, `mediaUri`, `relativePath`, `src`, CASE " +
                "WHEN LOWER(COALESCE(`mimeType`, '')) LIKE '%flac%' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.flac' THEN 'FLAC' " +
                "WHEN LOWER(COALESCE(`mimeType`, '')) LIKE '%wav%' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.wav' THEN 'WAV' " +
                "WHEN LOWER(COALESCE(`mimeType`, '')) LIKE '%aiff%' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.aiff' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.aif' THEN 'AIFF' " +
                "WHEN LOWER(COALESCE(`mimeType`, '')) LIKE '%alac%' THEN 'ALAC' " +
                "WHEN LOWER(COALESCE(`mimeType`, '')) LIKE '%opus%' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.opus' THEN 'OPUS' " +
                "WHEN LOWER(COALESCE(`mimeType`, '')) LIKE '%vorbis%' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.ogg' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.oga' THEN 'VORBIS' " +
                "WHEN LOWER(COALESCE(`mimeType`, '')) LIKE '%mpeg%' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.mp3' THEN 'MP3' " +
                "WHEN LOWER(COALESCE(`mimeType`, '')) LIKE '%aac%' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.m4a' OR " +
                "LOWER(COALESCE(`mediaUri`, '')) LIKE '%.aac' THEN 'AAC' " +
                "ELSE NULL END, `kbps`, NULL, NULL, `fileSize`, `lossless`, NULL, NULL, " +
                "`durationMs`, (CASE `src` WHEN 'LOCAL' THEN 10 WHEN 'BANDCAMP' THEN 9 " +
                "WHEN 'SOUNDCLOUD' THEN 8 WHEN 'DEEZER' THEN 7 WHEN 'YOUTUBE' THEN 6 " +
                "WHEN 'BILIBILI' THEN 5 WHEN 'NICONICO' THEN 4 WHEN 'PEERTUBE' THEN 3 " +
                "WHEN 'MEDIA_CCC' THEN 2 ELSE 1 END) * 100000000.0 " +
                "+ `lossless` * 10000000.0 + COALESCE(`kbps`, 0) * 1000.0, " +
                "CASE WHEN `type` = 0 AND `lastScannedAt` > 0 THEN `lastScannedAt` ELSE NULL END, " +
                "CASE WHEN `isMissing` = 1 THEN 1 ELSE 0 END, 0, `mimeType` " +
                "FROM `source_tracks`"
        )
        db.execSQL(
            "UPDATE `music_tracks` SET `canonicalAudioFileId` = (" +
                "SELECT a.`audioFileId` FROM `music_audio_files` a " +
                "WHERE a.`trackId` = `music_tracks`.`id` " +
                "AND a.`isQuarantined` = 0 AND a.`isUnavailable` = 0 " +
                "ORDER BY a.`qualityScore` DESC, a.`audioFileId` ASC LIMIT 1)"
        )
    }

    /** Keeps `music_track_stats` in sync with legacy writes that still target `music_tracks`. */
    fun createTrackStatsTriggers(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS `trg_music_tracks_stats_insert` " +
                "AFTER INSERT ON `music_tracks` BEGIN " +
                "INSERT OR IGNORE INTO `music_track_stats` " +
                "(`trackId`, `playCount`, `lastPlayedAt`, `liked`, `skipCount`) " +
                "VALUES (NEW.`id`, NEW.`playCount`, " +
                "CASE WHEN NEW.`lastPlayedAt` > 0 THEN NEW.`lastPlayedAt` ELSE NULL END, " +
                "NEW.`isFavorite`, 0); END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS `trg_music_tracks_stats_update` " +
                "AFTER UPDATE OF `playCount`, `lastPlayedAt`, `isFavorite` ON `music_tracks` " +
                "BEGIN " +
                "UPDATE `music_track_stats` SET `playCount` = NEW.`playCount`, " +
                "`lastPlayedAt` = CASE WHEN NEW.`lastPlayedAt` > 0 " +
                "THEN NEW.`lastPlayedAt` ELSE NULL END, " +
                "`liked` = NEW.`isFavorite` WHERE `trackId` = NEW.`id`; END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS `trg_music_tracks_stats_delete` " +
                "AFTER DELETE ON `music_tracks` BEGIN " +
                "DELETE FROM `music_track_stats` WHERE `trackId` = OLD.`id`; END"
        )
    }
}
