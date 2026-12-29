package org.schabi.newpipe.music.data.library

import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.PlaylistEntity
import org.schabi.newpipe.music.data.db.PlaylistTrackEntity
import org.schabi.newpipe.music.data.db.PlaylistWithCount
import org.schabi.newpipe.music.data.db.TrackEntity

/**
 * Relational playlist operations. A playlist only references [TrackEntity] rows through
 * [PlaylistTrackEntity]; adding, reordering or removing a membership never owns or copies an
 * audio file.
 */
class PlaylistRepository(private val db: MusicDatabase) {

    private val playlistDao = db.playlistDao()
    private val trackDao = db.trackDao()

    suspend fun list(): List<PlaylistEntity> = playlistDao.getAll()

    suspend fun listWithCounts(): List<PlaylistWithCount> = playlistDao.getAllWithCountAsList()

    suspend fun get(playlistId: Long): PlaylistEntity? = playlistDao.getById(playlistId)

    suspend fun create(
        name: String,
        coverUri: String? = null,
        isSmart: Boolean = false,
        rulesJson: String? = null,
        createdAt: Long = System.currentTimeMillis()
    ): Long = playlistDao.insert(
        PlaylistEntity(
            name = name.trim().ifBlank { "Untitled playlist" },
            createdAt = createdAt,
            updatedAt = createdAt,
            coverUri = coverUri,
            isSmart = isSmart,
            rulesJson = rulesJson
        )
    )

    suspend fun rename(playlistId: Long, name: String, now: Long = System.currentTimeMillis()) {
        playlistDao.rename(playlistId, name.trim().ifBlank { "Untitled playlist" }, now)
    }

    /** Deletes the playlist and its cross-references only; no Track or AudioFile is deleted. */
    suspend fun delete(playlistId: Long) {
        playlistDao.clearTracks(playlistId)
        playlistDao.delete(playlistId)
    }

    suspend fun entries(playlistId: Long): List<PlaylistTrackEntity> =
        playlistDao.entries(playlistId)

    suspend fun tracks(playlistId: Long): List<TrackEntity> = playlistDao.getTracks(playlistId)

    /**
     * Adds [trackId] once. Returns false when the membership already exists. Existing tracks are
     * shared by reference, so no audio file is written here.
     */
    suspend fun addTrack(
        playlistId: Long,
        trackId: Long,
        addedBy: String? = null,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (trackDao.getById(trackId) == null) {
            return false
        }
        val inserted = playlistDao.addTrack(
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackId = trackId,
                position = playlistDao.maxPosition(playlistId) + 1,
                addedAt = now,
                addedBy = addedBy
            )
        )
        if (inserted > 0) {
            playlistDao.touch(playlistId, now)
            return true
        }
        return false
    }

    /** Adds each missing track in order and returns how many memberships were created. */
    suspend fun addTracks(
        playlistId: Long,
        trackIds: List<Long>,
        addedBy: String? = null,
        now: Long = System.currentTimeMillis()
    ): Int {
        var added = 0
        trackIds.forEach { trackId ->
            if (addTrack(playlistId, trackId, addedBy, now)) {
                added++
            }
        }
        return added
    }

    /** Removes only the cross-reference; the AudioFile and Track stay in the library. */
    suspend fun removeTrack(
        playlistId: Long,
        trackId: Long,
        now: Long = System.currentTimeMillis()
    ) {
        playlistDao.removeTrack(playlistId, trackId)
        playlistDao.touch(playlistId, now)
    }

    suspend fun moveTrack(
        playlistId: Long,
        trackId: Long,
        offset: Int,
        now: Long = System.currentTimeMillis()
    ) {
        val ids = playlistDao.trackIds(playlistId).toMutableList()
        val from = ids.indexOf(trackId)
        if (from < 0) {
            return
        }
        val to = (from + offset).coerceIn(0, ids.lastIndex)
        if (to == from) {
            return
        }
        ids.removeAt(from)
        ids.add(to, trackId)
        ids.forEachIndexed { index, id -> playlistDao.setPosition(playlistId, id, index) }
        playlistDao.touch(playlistId, now)
    }

    suspend fun reorder(
        playlistId: Long,
        orderedTrackIds: List<Long>,
        now: Long = System.currentTimeMillis()
    ) {
        orderedTrackIds.forEachIndexed { index, trackId ->
            playlistDao.setPosition(playlistId, trackId, index)
        }
        playlistDao.touch(playlistId, now)
    }

    suspend fun membershipCount(trackId: Long): Int = playlistDao.countMemberships(trackId)

    suspend fun memberships(trackId: Long): List<PlaylistEntity> =
        playlistDao.entriesForTrack(trackId).mapNotNull { playlistDao.getById(it.playlistId) }
}
