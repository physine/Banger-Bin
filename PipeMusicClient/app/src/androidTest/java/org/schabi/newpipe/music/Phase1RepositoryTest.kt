package org.schabi.newpipe.music

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.schabi.newpipe.music.data.db.AudioFileEntity
import org.schabi.newpipe.music.data.db.DuplicateCandidateEntity
import org.schabi.newpipe.music.data.db.DuplicateStatus
import org.schabi.newpipe.music.data.db.GenreSource
import org.schabi.newpipe.music.data.db.MatchReason
import org.schabi.newpipe.music.data.db.MetadataSource
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.AudioFileRepository
import org.schabi.newpipe.music.data.library.PlaylistRepository
import org.schabi.newpipe.music.data.library.TrackRepository
import org.schabi.newpipe.music.quality.PlaybackSource

@RunWith(AndroidJUnit4::class)
class Phase1RepositoryTest {

    private lateinit var db: MusicDatabase
    private lateinit var tracks: TrackRepository
    private lateinit var audioFiles: AudioFileRepository
    private lateinit var playlists: PlaylistRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(MusicDatabase.TRACK_STATS_CALLBACK)
            .build()
        tracks = TrackRepository(db)
        audioFiles = AudioFileRepository(db)
        playlists = PlaylistRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun sameTrackInFivePlaylistsHasOneAudioFileAndFiveCrossRefs() = runBlocking {
        val trackId = tracks.insertTrack(
            track(
                identity = "local|five-playlists",
                type = TRACK_TYPE_LOCAL,
                title = "One Song",
                mediaUri = "content://music/tree/one.flac",
                mimeType = "audio/flac",
                bitrateBps = 900_000,
                fileSize = 42_000_000,
                playCount = 2,
                isFavorite = true,
                lastPlayedAt = 1_000,
                addedAt = 100
            ),
            audioFile = AudioFileEntity(
                trackId = 0,
                uri = "content://music/tree/one.flac",
                source = PlaybackSource.LOCAL,
                codec = "FLAC",
                bitrateKbps = 900,
                sampleRateHz = 44_100,
                channels = 2,
                fileSizeBytes = 42_000_000,
                isLossless = true,
                durationMs = 200_000,
                mimeType = "audio/flac"
            )
        )
        assertTrue(trackId > 0)

        val playlistIds = (1..5).map { playlists.create("Playlist $it") }
        playlistIds.forEach { playlistId ->
            assertTrue(playlists.addTrack(playlistId, trackId, addedBy = "test"))
            assertFalse(playlists.addTrack(playlistId, trackId, addedBy = "test"))
        }

        assertEquals(1, db.audioFileDao().countForTrack(trackId))
        assertEquals(1, db.audioFileDao().count())
        assertEquals(5, db.playlistDao().countMemberships(trackId))
        assertEquals(5, db.playlistDao().countAllEntries())
        assertEquals(1, db.trackStatsDao().get(trackId)?.trackId?.let { 1 } ?: 0)

        playlists.removeTrack(playlistIds.first(), trackId)

        assertEquals(1, db.audioFileDao().countForTrack(trackId))
        assertEquals(4, db.playlistDao().countMemberships(trackId))
    }

    @Test
    fun mergeTracksPreservesPlaylistsAndStatsAndPromotesFlacOverOpus() = runBlocking {
        val keepId = tracks.insertTrack(
            track(
                identity = "stream|0|keep",
                type = TRACK_TYPE_STREAM,
                title = "Song",
                artist = "Artist",
                album = "Old Album",
                mediaUri = "/files/music/keep.opus",
                mimeType = "audio/opus",
                serviceId = 0,
                bitrateBps = 160_000,
                fileSize = 3_600_000,
                playCount = 2,
                isFavorite = false,
                lastPlayedAt = 1_000,
                createdAt = 100,
                addedAt = 100
            )
        )
        val opusId = audioFiles.addFile(
            audioFile(
                trackId = keepId,
                uri = "/files/music/keep.opus",
                source = PlaybackSource.YOUTUBE,
                codec = "OPUS",
                bitrateKbps = 160,
                fileSizeBytes = 3_600_000,
                isLossless = false,
                mimeType = "audio/opus"
            )
        )
        tracks.setProvenance(keepId, TrackRepository.FIELD_TITLE, MetadataSource.EXTRACTOR, 0.6f)
        tracks.setProvenance(keepId, TrackRepository.FIELD_ALBUM, MetadataSource.EXTRACTOR, 0.6f)

        val duplicateId = tracks.insertTrack(
            track(
                identity = "local|duplicate-flac",
                type = TRACK_TYPE_LOCAL,
                title = "Song (Manual Title)",
                artist = "Artist",
                album = "Better Album",
                mediaUri = "/files/music/duplicate.flac",
                mimeType = "audio/flac",
                bitrateBps = 900_000,
                fileSize = 42_000_000,
                playCount = 3,
                isFavorite = true,
                lastPlayedAt = 2_000,
                createdAt = 50,
                addedAt = 2_000
            )
        )
        val flacId = audioFiles.addFile(
            audioFile(
                trackId = duplicateId,
                uri = "/files/music/duplicate.flac",
                source = PlaybackSource.LOCAL,
                codec = "FLAC",
                bitrateKbps = 900,
                sampleRateHz = 44_100,
                channels = 2,
                fileSizeBytes = 42_000_000,
                isLossless = true,
                mimeType = "audio/flac"
            )
        )
        tracks.setProvenance(
            duplicateId,
            TrackRepository.FIELD_TITLE,
            MetadataSource.MANUAL,
            1f
        )

        val sharedPlaylist = playlists.create("Shared")
        playlists.addTrack(sharedPlaylist, keepId)
        playlists.addTrack(sharedPlaylist, duplicateId)
        val duplicateOnlyPlaylist = playlists.create("Duplicate only")
        playlists.addTrack(duplicateOnlyPlaylist, duplicateId)

        tracks.attachGenre(keepId, "Rock", GenreSource.MANUAL, 1f)
        tracks.attachGenre(duplicateId, "Rock", GenreSource.ML_PREDICTED, 0.5f)
        tracks.attachGenre(duplicateId, "Pop", GenreSource.EMBEDDED, 0.8f)

        val keepStats = db.trackStatsDao().get(keepId)!!
        db.trackStatsDao().upsert(keepStats.copy(skipCount = 4))
        val duplicateStats = db.trackStatsDao().get(duplicateId)!!
        db.trackStatsDao().upsert(duplicateStats.copy(skipCount = 6))

        val candidateId = db.duplicateCandidateDao().insert(
            DuplicateCandidateEntity(
                trackIdA = keepId,
                trackIdB = duplicateId,
                similarityScore = 0.97f,
                matchReason = MatchReason.FINGERPRINT_EXACT
            )
        )
        db.historyDao().insert(org.schabi.newpipe.music.data.db.PlayHistoryEntity(trackId = duplicateId))

        val result = tracks.mergeTracks(keepId, duplicateId)

        assertEquals(keepId, result.keptTrackId)
        assertEquals(flacId, result.canonicalAudioFileId)
        assertEquals(1, result.quarantinedAudioFiles)
        assertEquals(1, result.movedPlaylistEntries)

        val merged = db.trackDao().getById(keepId)!!
        assertEquals(flacId, merged.canonicalAudioFileId)
        assertEquals("/files/music/duplicate.flac", merged.mediaUri)
        assertEquals(42_000_000L, merged.fileSize)
        assertEquals("Song (Manual Title)", merged.title)
        assertEquals("Better Album", merged.album)
        assertEquals(5, merged.playCount)
        assertTrue(merged.isFavorite)
        assertEquals(2_000L, merged.lastPlayedAt)
        assertEquals(50L, merged.createdAt)
        assertNull(db.trackDao().getById(duplicateId))

        val mergedStats = db.trackStatsDao().get(keepId)!!
        assertEquals(5, mergedStats.playCount)
        assertTrue(mergedStats.liked)
        assertEquals(2_000L, mergedStats.lastPlayedAt)
        assertEquals(10, mergedStats.skipCount)

        val opus = db.audioFileDao().getById(opusId)!!
        assertEquals(keepId, opus.trackId)
        assertTrue(opus.isQuarantined)
        val flac = db.audioFileDao().getById(flacId)!!
        assertEquals(keepId, flac.trackId)
        assertFalse(flac.isQuarantined)
        assertEquals(2, db.audioFileDao().countForTrack(keepId))
        assertEquals(1, db.audioFileDao().countActiveForTrack(keepId))

        assertEquals(2, db.playlistDao().countMemberships(keepId))
        assertEquals(0, db.playlistDao().countMemberships(duplicateId))
        assertEquals(1, db.playlistDao().entries(sharedPlaylist).size)
        val onlyDuplicateTracks = playlists.tracks(duplicateOnlyPlaylist)
        assertEquals(1, onlyDuplicateTracks.size)
        assertEquals(keepId, onlyDuplicateTracks.first().id)

        assertEquals(
            MetadataSource.MANUAL,
            db.metadataProvenanceDao().get(keepId, TrackRepository.FIELD_TITLE)?.source
        )
        val genres = db.trackGenreDao().forTrack(keepId)
        assertEquals(2, genres.size)
        assertTrue(genres.any { it.confidence == 1f && it.source == GenreSource.MANUAL })
        assertTrue(genres.any { it.confidence == 0.8f && it.source == GenreSource.EMBEDDED })
        assertEquals(
            DuplicateStatus.MERGED,
            db.duplicateCandidateDao().getAll().first { it.id == candidateId }.status
        )
        assertNotNull(merged.canonicalAudioFileId)
    }

    private fun track(
        identity: String,
        type: Int,
        title: String,
        artist: String = "Artist",
        album: String = "Album",
        mediaUri: String? = null,
        mimeType: String? = null,
        serviceId: Int = 0,
        bitrateBps: Int = 0,
        fileSize: Long = 0,
        playCount: Int = 0,
        isFavorite: Boolean = false,
        lastPlayedAt: Long = 0,
        addedAt: Long = System.currentTimeMillis(),
        createdAt: Long = 0
    ): TrackEntity = TrackEntity(
        identity = identity,
        type = type,
        title = title,
        artist = artist,
        album = album,
        durationMs = 180_000,
        artworkUri = "/art/cover.jpg",
        mediaUri = mediaUri,
        remoteUrl = if (type == TRACK_TYPE_STREAM) "https://example.com/$identity" else null,
        serviceId = serviceId,
        mimeType = mimeType,
        fileSize = fileSize,
        downloadState = if (mediaUri != null && type == TRACK_TYPE_STREAM) 3 else 0,
        addedAt = addedAt,
        lastPlayedAt = lastPlayedAt,
        playCount = playCount,
        isFavorite = isFavorite,
        bitrateBps = bitrateBps,
        createdAt = createdAt.takeIf { it > 0 } ?: addedAt,
        updatedAt = createdAt.takeIf { it > 0 } ?: addedAt
    )

    private fun audioFile(
        trackId: Long,
        uri: String,
        source: PlaybackSource,
        codec: String,
        bitrateKbps: Int,
        fileSizeBytes: Long,
        isLossless: Boolean,
        mimeType: String,
        sampleRateHz: Int? = null,
        channels: Int? = null
    ): AudioFileEntity = AudioFileEntity(
        trackId = trackId,
        uri = uri,
        source = source,
        codec = codec,
        bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz,
        channels = channels,
        fileSizeBytes = fileSizeBytes,
        isLossless = isLossless,
        durationMs = 180_000,
        mimeType = mimeType
    )
}
