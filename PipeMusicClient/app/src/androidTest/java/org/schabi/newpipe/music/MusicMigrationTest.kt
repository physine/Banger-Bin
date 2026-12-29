package org.schabi.newpipe.music

import android.database.Cursor
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.schabi.newpipe.music.data.db.MusicDatabase

@RunWith(AndroidJUnit4::class)
class MusicMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MusicDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate3To4BackfillsAudioFilesMetadataAndStats() {
        helper.createDatabase(TEST_DB, 3).use { db ->
            db.insertV3Track(
                id = 1,
                identity = "local|doc-one",
                type = 0,
                title = "Local Song",
                artist = "Artist One",
                album = "Album One",
                durationMs = 200_000,
                mediaUri = "content://tree/one",
                mimeType = "audio/flac",
                fileSize = 42_000_000,
                addedAt = 1_000,
                lastPlayedAt = 2_000,
                playCount = 3,
                isFavorite = 1,
                bitrateBps = 900_000,
                relativePath = "Folder/Local Song.flac",
                isMissing = 0,
                lastScannedAt = 5_000
            )
            db.insertV3Track(
                id = 2,
                identity = "stream|0|https://example.com/downloaded",
                type = 1,
                title = "Downloaded Song",
                artist = "Artist One",
                album = "Album One",
                durationMs = 180_000,
                mediaUri = "/files/music/Downloaded Song.opus",
                mimeType = "audio/opus",
                fileSize = 3_600_000,
                downloadState = 3,
                serviceId = 0,
                addedAt = 3_000,
                bitrateBps = 160_000
            )
            db.insertV3Track(
                id = 3,
                identity = "stream|0|https://example.com/stream-only",
                type = 1,
                title = "Stream Only",
                artist = "Artist One",
                album = "Album One",
                addedAt = 4_000
            )
            db.execSQL(
                "INSERT INTO music_playlists (id, name, createdAt, updatedAt, remoteKey, " +
                    "remoteServiceId, remoteUrl, remoteName, lastSyncedAt) " +
                    "VALUES (1, 'Test Playlist', 1, 1, NULL, NULL, NULL, NULL, 0)"
            )
            db.execSQL(
                "INSERT INTO music_playlist_tracks (playlistId, trackId, position, addedAt, " +
                    "remoteManaged) VALUES (1, 1, 0, 1_000, 0)"
            )
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            4,
            true,
            MusicDatabase.MIGRATION_3_4
        )
        db.use {
            assertEquals(3, it.count("SELECT COUNT(*) FROM music_tracks"))
            assertEquals(2, it.count("SELECT COUNT(*) FROM music_audio_files"))
            assertEquals(1, it.count("SELECT COUNT(*) FROM music_artists"))
            assertEquals(1, it.count("SELECT COUNT(*) FROM music_albums"))
            assertEquals(3, it.count("SELECT COUNT(*) FROM music_track_artists"))
            assertEquals(3, it.count("SELECT COUNT(*) FROM music_track_stats"))
            assertEquals(9, it.count("SELECT COUNT(*) FROM music_metadata_provenance"))

            val local = it.row(
                "SELECT canonicalAudioFileId, albumId, createdAt, updatedAt, metadataConfidence " +
                    "FROM music_tracks WHERE id = 1"
            )
            assertNotNull(local.long("canonicalAudioFileId"))
            assertNotNull(local.long("albumId"))
            assertEquals(1_000L, local.long("createdAt"))
            assertEquals(1_000L, local.long("updatedAt"))
            assertEquals(0.8f, local.float("metadataConfidence"), 0.001f)

            val stream = it.row(
                "SELECT canonicalAudioFileId, albumId FROM music_tracks WHERE id = 2"
            )
            assertNotNull(stream.long("canonicalAudioFileId"))
            assertNotNull(stream.long("albumId"))

            val streamOnly = it.row(
                "SELECT canonicalAudioFileId, albumId FROM music_tracks WHERE id = 3"
            )
            assertNull(streamOnly.nullableLong("canonicalAudioFileId"))
            assertNotNull(streamOnly.nullableLong("albumId"))

            val localFile = it.row(
                "SELECT * FROM music_audio_files WHERE trackId = 1"
            )
            assertEquals("LOCAL", localFile.text("source"))
            assertEquals("FLAC", localFile.text("codec"))
            assertEquals(1, localFile.int("isLossless"))
            assertEquals(900, localFile.int("bitrateKbps"))
            assertEquals("audio/flac", localFile.text("mimeType"))
            assertEquals("Folder/Local Song.flac", localFile.text("relativePath"))
            assertEquals(42_000_000L, localFile.long("fileSizeBytes"))
            assertEquals(0, localFile.int("isUnavailable"))
            assertEquals(local.long("canonicalAudioFileId"), localFile.long("audioFileId"))

            val downloaded = it.row(
                "SELECT * FROM music_audio_files WHERE trackId = 2"
            )
            assertEquals("YOUTUBE", downloaded.text("source"))
            assertEquals("OPUS", downloaded.text("codec"))
            assertEquals(0, downloaded.int("isLossless"))
            assertEquals(160, downloaded.int("bitrateKbps"))
            assertEquals("audio/opus", downloaded.text("mimeType"))

            val stats = it.row("SELECT * FROM music_track_stats WHERE trackId = 1")
            assertEquals(3, stats.int("playCount"))
            assertEquals(1, stats.int("liked"))
            assertEquals(2_000L, stats.long("lastPlayedAt"))

            val playlist = it.row("SELECT * FROM music_playlists WHERE id = 1")
            assertEquals("Test Playlist", playlist.text("name"))
            assertEquals(0, playlist.int("isSmart"))
            assertNull(playlist.text("coverUri"))
            assertNull(playlist.text("rulesJson"))

            val membership = it.row("SELECT * FROM music_playlist_tracks WHERE playlistId = 1")
            assertNull(membership.text("addedBy"))
            assertEquals(1, membership.int("trackId"))

            assertEquals(
                1,
                it.count(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' " +
                        "AND name = 'trg_music_tracks_stats_insert'"
                )
            )
            assertTrue(
                it.count(
                    "SELECT COUNT(*) FROM music_metadata_provenance WHERE trackId = 1 " +
                        "AND fieldName = 'title' AND source = 'EMBEDDED'"
                ) == 1
            )
            assertFalse(
                it.count(
                    "SELECT COUNT(*) FROM music_metadata_provenance WHERE trackId = 2 " +
                        "AND fieldName = 'title' AND source = 'EXTRACTOR'"
                ) == 0
            )
        }
    }

    private fun SupportSQLiteDatabase.insertV3Track(
        id: Long,
        identity: String,
        type: Int,
        title: String,
        artist: String = "Artist One",
        album: String = "Album One",
        durationMs: Long = 180_000,
        artworkUri: String? = null,
        mediaUri: String? = null,
        mimeType: String? = null,
        fileSize: Long = 0,
        downloadState: Int = 0,
        serviceId: Int = 0,
        addedAt: Long = 1_000,
        lastPlayedAt: Long = 0,
        playCount: Int = 0,
        isFavorite: Int = 0,
        bitrateBps: Int = 0,
        relativePath: String? = null,
        isMissing: Int = 0,
        lastScannedAt: Long = 0
    ) {
        execSQL(
            "INSERT INTO music_tracks (id, identity, type, title, artist, album, durationMs, " +
                "artworkUri, mediaUri, remoteUrl, serviceId, thumbnailUrl, sourceUri, " +
                "mimeType, fileSize, downloadState, downloadProgress, downloadError, addedAt, " +
                "lastPlayedAt, playCount, isFavorite, treeUri, relativePath, rootName, " +
                "bitrateBps, isMissing, sourceModifiedAt, lastScannedAt) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, NULL, NULL, ?, ?, ?, 0, NULL, ?, ?, " +
                "?, ?, NULL, ?, NULL, ?, ?, 0, ?)",
            arrayOf<Any?>(
                id, identity, type, title, artist, album, durationMs, artworkUri, mediaUri,
                serviceId, mimeType, fileSize, downloadState, addedAt, lastPlayedAt, playCount,
                isFavorite, relativePath, bitrateBps, isMissing, lastScannedAt
            )
        )
    }

    private fun SupportSQLiteDatabase.count(sql: String): Int =
        query(sql).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private fun SupportSQLiteDatabase.row(sql: String): Row =
        query(sql).use { cursor ->
            if (!cursor.moveToFirst()) {
                error("Query returned no rows: $sql")
            }
            val values = mutableMapOf<String, Any?>()
            for (index in 0 until cursor.columnCount) {
                values[cursor.getColumnName(index)] = when (cursor.getType(index)) {
                    Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                    Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                    Cursor.FIELD_TYPE_STRING -> cursor.getString(index)
                    Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(index)
                    else -> null
                }
            }
            Row(values)
        }

    private class Row(private val values: Map<String, Any?>) {
        fun int(column: String): Int = (values[column] as Number).toInt()
        fun long(column: String): Long = (values[column] as Number).toLong()
        fun nullableLong(column: String): Long? = (values[column] as? Number)?.toLong()
        fun float(column: String): Float = (values[column] as Number).toFloat()
        fun text(column: String): String? = values[column] as String?
    }

    private companion object {
        const val TEST_DB = "phase1-migration-test.db"
    }
}
