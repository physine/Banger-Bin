package org.schabi.newpipe.music.data.library

import org.schabi.newpipe.music.data.db.AudioFileEntity
import org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.quality.AudioFileFormat
import org.schabi.newpipe.music.quality.AudioQualityScorer
import org.schabi.newpipe.music.quality.PlaybackSource
import org.schabi.newpipe.music.quality.QualityProfile
import org.schabi.newpipe.music.quality.StreamQualityMapper

/**
 * Owns physical [AudioFileEntity] rows. The legacy file/download columns on [TrackEntity] are
 * kept mirrored by [refreshCanonical] while older screens and the player still read them.
 */
class AudioFileRepository(private val db: MusicDatabase) {

    private val audioFileDao = db.audioFileDao()
    private val trackDao = db.trackDao()

    fun profile(file: AudioFileEntity, track: TrackEntity? = null): QualityProfile = QualityProfile(
        source = file.source,
        isLossless = file.isLossless,
        bitrateKbps = file.bitrateKbps,
        sampleRateHz = file.sampleRateHz,
        channels = file.channels,
        fileSizeBytes = file.fileSizeBytes,
        hasArtwork = !track?.artworkUri.isNullOrBlank(),
        hasLyrics = !track?.lyricsUri.isNullOrBlank(),
        metadataCompleteness = track?.metadataConfidence ?: 0f
    )

    fun qualityScore(file: AudioFileEntity, track: TrackEntity? = null): Double =
        AudioQualityScorer.score(profile(file, track))

    /** Picks the best playable copy; unavailable and quarantined files never win. */
    fun pickBest(files: List<AudioFileEntity>, track: TrackEntity? = null): AudioFileEntity? =
        files.asSequence()
            .filter { !it.isUnavailable && !it.isQuarantined }
            .maxWithOrNull(
                compareBy<AudioFileEntity> { qualityScore(it, track) }
                    .thenBy { it.fileSizeBytes }
                    .thenBy { it.audioFileId }
            )

    suspend fun addFile(file: AudioFileEntity, refreshCanonical: Boolean = true): Long {
        val track = trackDao.getById(file.trackId) ?: error("Unknown track ${file.trackId}")
        val scored = file.copy(qualityScore = qualityScore(file, track))
        val id = audioFileDao.insert(scored)
        if (refreshCanonical) {
            refreshCanonical(track.id)
        }
        return id
    }

    suspend fun getById(audioFileId: Long): AudioFileEntity? = audioFileDao.getById(audioFileId)

    suspend fun listForTrack(trackId: Long): List<AudioFileEntity> =
        audioFileDao.getForTrack(trackId)

    suspend fun pickCanonical(trackId: Long): AudioFileEntity? {
        val track = trackDao.getById(trackId) ?: return null
        return pickBest(audioFileDao.getForTrack(trackId), track)
    }

    suspend fun canonicalFor(trackId: Long): AudioFileEntity? {
        val track = trackDao.getById(trackId) ?: return null
        val files = audioFileDao.getForTrack(trackId)
        return files.firstOrNull {
            it.audioFileId == track.canonicalAudioFileId && !it.isUnavailable && !it.isQuarantined
        } ?: pickBest(files, track)
    }

    /**
     * Recomputes the canonical file and mirrors it onto the legacy track fields used by the
     * current player. Returns null when no playable copy exists.
     */
    suspend fun refreshCanonical(trackId: Long): AudioFileEntity? {
        val track = trackDao.getById(trackId) ?: return null
        val best = pickBest(audioFileDao.getForTrack(trackId), track)
        val updated = mirror(track, best)
        if (updated != track) {
            trackDao.update(updated)
        }
        return best
    }

    private fun mirror(track: TrackEntity, best: AudioFileEntity?): TrackEntity {
        if (best == null) {
            return if (track.canonicalAudioFileId == null) track else track.copy(
                canonicalAudioFileId = null,
                updatedAt = System.currentTimeMillis()
            )
        }
        val stream = track.type == TRACK_TYPE_STREAM
        return track.copy(
            canonicalAudioFileId = best.audioFileId,
            mediaUri = best.uri,
            fileSize = best.fileSizeBytes,
            mimeType = best.mimeType ?: track.mimeType,
            bitrateBps = (best.bitrateKbps ?: 0).coerceAtLeast(0) * 1000,
            downloadState = if (stream) DOWNLOAD_COMPLETED else track.downloadState,
            isMissing = if (track.type == TRACK_TYPE_LOCAL) best.isUnavailable else track.isMissing,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * Creates or updates the AudioFile row that corresponds to the legacy file fields of [track].
     * Local imports and completed downloads update those fields first; this keeps the physical
     * table in sync without changing any existing screen behaviour.
     */
    suspend fun syncLegacyFile(track: TrackEntity): AudioFileEntity? {
        val uri = track.mediaUri?.takeIf { it.isNotBlank() } ?: return null
        val source = legacySource(track)
        val files = audioFileDao.getForTrack(track.id)
        val existing = files.firstOrNull { it.uri == uri }
            ?: files.firstOrNull { it.source == source && it.audioFileId == track.canonicalAudioFileId }
            ?: files.firstOrNull { it.source == source }
        val next = existing?.copy(
            uri = uri,
            relativePath = track.relativePath,
            source = source,
            codec = AudioFileFormat.codec(track.mimeType ?: existing.mimeType, uri),
            bitrateKbps = AudioFileFormat.bitrateKbps(track.bitrateBps),
            fileSizeBytes = track.fileSize,
            isLossless = AudioFileFormat.isLossless(track.mimeType ?: existing.mimeType, uri),
            durationMs = track.durationMs,
            mimeType = track.mimeType ?: existing.mimeType,
            isUnavailable = track.isMissing,
            isQuarantined = false
        ) ?: AudioFileEntity(
            trackId = track.id,
            uri = uri,
            relativePath = track.relativePath,
            source = source,
            codec = AudioFileFormat.codec(track.mimeType, uri),
            bitrateKbps = AudioFileFormat.bitrateKbps(track.bitrateBps),
            fileSizeBytes = track.fileSize,
            isLossless = AudioFileFormat.isLossless(track.mimeType, uri),
            durationMs = track.durationMs,
            mimeType = track.mimeType,
            isUnavailable = track.isMissing
        )
        val scored = next.copy(qualityScore = qualityScore(next, track))
        if (existing == null) {
            audioFileDao.insert(scored)
        } else {
            audioFileDao.update(scored)
        }
        return refreshCanonical(track.id)
    }

    suspend fun markUnavailable(audioFileId: Long, unavailable: Boolean) {
        val file = audioFileDao.getById(audioFileId) ?: return
        audioFileDao.setUnavailable(audioFileId, unavailable)
        refreshCanonical(file.trackId)
    }

    suspend fun markQuarantined(audioFileId: Long, quarantined: Boolean) {
        val file = audioFileDao.getById(audioFileId) ?: return
        audioFileDao.setQuarantined(audioFileId, quarantined)
        refreshCanonical(file.trackId)
    }

    suspend fun deleteForTrack(trackId: Long) = audioFileDao.deleteForTrack(trackId)

    suspend fun totalActiveBytes(): Long = audioFileDao.totalActiveBytes()

    suspend fun totalQuarantinedBytes(): Long = audioFileDao.totalQuarantinedBytes()

    private fun legacySource(track: TrackEntity): PlaybackSource =
        if (track.type == TRACK_TYPE_LOCAL) PlaybackSource.LOCAL else StreamQualityMapper.sourceOf(track.serviceId)
}
