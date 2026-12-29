package org.schabi.newpipe.music.sync

import androidx.room.withTransaction
import org.schabi.newpipe.music.data.MusicRepository
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.PlaylistEntity
import org.schabi.newpipe.music.data.db.PlaylistTrackEntity
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackEntity
import java.util.UUID

/** Position helper for playlists that mix synced songs with songs that only exist locally. */
object PlaylistLayout {

    /**
     * Builds the new song order of a playlist: the synced songs in [synced] order, with every
     * local-only song of [existing] kept at the position it had.
     *
     * @param existing current entries as (track id, synced) in playlist order
     */
    fun rebuild(existing: List<Pair<Long, Boolean>>, synced: List<Long>): List<Long> {
        val localOnly = existing.filter { !it.second }.map { it.first }.toSet()
        val result = synced.filter { it !in localOnly }.distinct().toMutableList()
        existing.forEachIndexed { index, (id, isSynced) ->
            if (!isSynced && id !in result) {
                result.add(index.coerceAtMost(result.size), id)
            }
        }
        return result
    }
}

/** Reads and changes the playlists and favourites of the music database for sync. */
class RoomSyncLocalStore(
    private val db: MusicDatabase,
    private val repository: MusicRepository,
    private val state: SyncStateStore,
    private val defaultName: () -> String
) : SyncLocalStore {

    private val playlistDao = db.playlistDao()
    private val trackDao = db.trackDao()

    override suspend fun read(): SyncLibrary {
        val playlists = playlistDao.getAll()
        val stored = state.loadLinks()
        val links = stored.filterKeys { id -> playlists.any { it.id == id } }.toMutableMap()
        val synced = playlists.map { playlist ->
            val uid = links.getOrPut(playlist.id) { UUID.randomUUID().toString() }
            SyncPlaylist(
                uid = uid,
                name = playlist.name,
                createdAt = playlist.createdAt,
                tracks = playlistDao.getTracks(playlist.id).mapNotNull { it.toSyncTrack() }
            )
        }
        if (links != stored) {
            state.saveLinks(links)
        }
        return SyncLibrary(
            playlists = synced,
            favorites = trackDao.getFavorites().mapNotNull { it.toSyncTrack() }
        )
    }

    override suspend fun rebind(remap: Map<String, String>) {
        if (remap.isEmpty()) {
            return
        }
        state.saveLinks(state.loadLinks().mapValues { (_, uid) -> remap[uid] ?: uid })
    }

    override suspend fun apply(current: SyncLibrary, target: SyncLibrary) {
        val links = state.loadLinks().toMutableMap()
        db.withTransaction {
            val idByUid = links.entries.associate { (id, uid) -> uid to id }
            val currentByUid = current.playlists.associateBy { it.uid }
            val targetUids = target.playlists.mapTo(HashSet()) { it.uid }
            val now = System.currentTimeMillis()

            current.playlists.filter { it.uid !in targetUids }.forEach { removed ->
                val id = idByUid[removed.uid] ?: return@forEach
                repository.deletePlaylist(id)
                links.remove(id)
            }

            target.playlists.forEach { playlist ->
                val name = playlist.name.ifBlank { defaultName() }
                val existingId = idByUid[playlist.uid]?.takeIf { playlistDao.getById(it) != null }
                val before = currentByUid[playlist.uid].takeIf { existingId != null }
                val id = existingId ?: playlistDao.insert(
                    PlaylistEntity(
                        name = name,
                        createdAt = playlist.createdAt.takeIf { it > 0 } ?: now,
                        updatedAt = now
                    )
                ).also { links[it] = playlist.uid }
                if (existingId != null && before?.name != playlist.name) {
                    playlistDao.rename(id, name, now)
                }
                if (before == null || before.trackKeys != playlist.trackKeys) {
                    replaceTracks(id, playlist.tracks, now)
                }
            }

            val targetFavorites = target.favorites.mapTo(HashSet()) { it.key }
            val currentFavorites = current.favorites.mapTo(HashSet()) { it.key }
            current.favorites.filter { it.key !in targetFavorites }.forEach { track ->
                repository.findStreamTrack(track.serviceId, track.url)?.let {
                    trackDao.setFavorite(it.id, false)
                }
            }
            target.favorites.filter { it.key !in currentFavorites }.forEach { track ->
                trackDao.setFavorite(ensureTrack(track).id, true)
            }
        }
        state.saveLinks(links)
    }

    private suspend fun replaceTracks(playlistId: Long, tracks: List<SyncTrack>, now: Long) {
        val entries = playlistDao.entries(playlistId)
        val rows = repository.getTracks(entries.map { it.trackId }).associateBy { it.id }
        val existing = entries.map { entry ->
            entry.trackId to (rows[entry.trackId]?.toSyncTrack() != null)
        }
        val synced = tracks.map { ensureTrack(it).id }
        val order = PlaylistLayout.rebuild(existing, synced)
        val addedAt = entries.associate { it.trackId to it.addedAt }
        // GitHub sync must not turn remote-managed members of a linked playlist into manual
        // entries, otherwise a later refresh could no longer remove songs deleted on YouTube.
        val remoteManaged = entries.associate { it.trackId to it.remoteManaged }
        playlistDao.clearTracks(playlistId)
        order.forEachIndexed { index, trackId ->
            playlistDao.addTrack(
                PlaylistTrackEntity(
                    playlistId = playlistId,
                    trackId = trackId,
                    position = index,
                    addedAt = addedAt[trackId] ?: now,
                    remoteManaged = remoteManaged[trackId] ?: false
                )
            )
        }
        playlistDao.touch(playlistId, now)
    }

    /** Existing rows are left as they are; only songs new to this device are inserted. */
    private suspend fun ensureTrack(track: SyncTrack): TrackEntity =
        repository.findStreamTrack(track.serviceId, track.url)
            ?: repository.ensureStreamTrack(
                serviceId = track.serviceId,
                url = track.url,
                title = track.title,
                artist = track.artist,
                durationMs = track.durationMs,
                thumbnailUrl = track.thumbnailUrl,
                album = track.album
            )

    private fun TrackEntity.toSyncTrack(): SyncTrack? {
        val url = remoteUrl
        if (type != TRACK_TYPE_STREAM || url.isNullOrBlank()) {
            return null
        }
        return SyncTrack(
            serviceId = serviceId,
            url = url,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            thumbnailUrl = thumbnailUrl
        )
    }
}
