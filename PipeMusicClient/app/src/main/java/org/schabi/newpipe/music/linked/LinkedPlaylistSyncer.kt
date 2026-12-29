package org.schabi.newpipe.music.linked

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.music.data.MusicRepository
import org.schabi.newpipe.music.stream.MusicSearchRepository
import org.schabi.newpipe.music.stream.PlaylistPaging
import org.schabi.newpipe.music.ui.viewmodel.SearchSong

data class LinkedPlaylistSyncResult(
    val playlistId: Long,
    val name: String,
    val trackCount: Int,
    val created: Boolean
)

data class LinkedPlaylistSyncSummary(
    val synced: Int,
    val failed: Int
)

private data class RemotePlaylistSnapshot(
    val name: String,
    val songs: List<SearchSong>
)

/** Serialises remote refreshes across the foreground UI and the periodic worker. */
private val linkedPlaylistSyncMutex = Mutex()

/**
 * Imports a remote playlist as a linked local playlist and refreshes existing links. Only remote
 * pages up to [PlaylistPaging.MAX_SONGS] are read, matching what the link sheet can show and play.
 * A failed or empty fetch never clears the existing local playlist.
 */
class LinkedPlaylistSyncer(
    context: Context,
    private val search: MusicSearchRepository,
    private val repository: MusicRepository
) {
    private val appContext = context.applicationContext

    /** Save a pasted playlist link, or update it when that remote playlist is already linked. */
    suspend fun importOrSync(serviceId: Int, url: String): LinkedPlaylistSyncResult {
        val remoteKey = PlaylistLinks.canonicalKey(serviceId, url)
        val canonicalUrl = PlaylistLinks.canonicalUrl(serviceId, url)
        return linkedPlaylistSyncMutex.withLock {
            syncLocked(serviceId, canonicalUrl, remoteKey)
        }
    }

    /** Refresh one linked local playlist; returns null for an ordinary, non-linked playlist. */
    suspend fun syncById(playlistId: Long): LinkedPlaylistSyncResult? {
        val playlist = repository.getPlaylist(playlistId) ?: return null
        val remoteKey = playlist.remoteKey ?: return null
        val serviceId = playlist.remoteServiceId ?: return null
        val remoteUrl = playlist.remoteUrl ?: return null
        return linkedPlaylistSyncMutex.withLock {
            syncLocked(serviceId, remoteUrl, remoteKey)
        }
    }

    /** Called by the periodic background worker; one broken link never blocks the others. */
    suspend fun syncAll(): LinkedPlaylistSyncSummary {
        var synced = 0
        var failed = 0
        for (playlist in repository.linkedPlaylists()) {
            val remoteKey = playlist.remoteKey ?: continue
            val serviceId = playlist.remoteServiceId ?: continue
            val remoteUrl = playlist.remoteUrl ?: continue
            try {
                linkedPlaylistSyncMutex.withLock {
                    syncLocked(serviceId, remoteUrl, remoteKey)
                }
                synced += 1
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed += 1
                Log.w(
                    TAG,
                    "Linked playlist ${playlist.id} refresh failed (${error.javaClass.simpleName})"
                )
            }
        }
        return LinkedPlaylistSyncSummary(synced = synced, failed = failed)
    }

    private suspend fun syncLocked(
        serviceId: Int,
        remoteUrl: String,
        remoteKey: String
    ): LinkedPlaylistSyncResult {
        val remote = loadRemotePlaylist(serviceId, remoteUrl)
        if (remote.songs.isEmpty()) {
            throw IllegalStateException(appContext.getString(R.string.pm_link_playlist_empty))
        }
        val tracks = remote.songs.map { song ->
            repository.ensureStreamTrack(
                serviceId = serviceId,
                url = song.url,
                title = song.title,
                artist = song.artist,
                durationMs = song.durationMs,
                thumbnailUrl = song.thumbnailUrl,
                album = song.album.takeIf { it.isNotBlank() }
            )
        }
        val save = repository.applyLinkedPlaylist(
            remoteKey = remoteKey,
            remoteServiceId = serviceId,
            remoteUrl = remoteUrl,
            remoteName = remote.name,
            tracks = tracks
        )
        return LinkedPlaylistSyncResult(
            playlistId = save.playlistId,
            name = save.name,
            trackCount = save.trackCount,
            created = save.created
        )
    }

    private suspend fun loadRemotePlaylist(serviceId: Int, url: String): RemotePlaylistSnapshot =
        withContext(Dispatchers.IO) {
            val first = search.loadPlaylist(serviceId, url)
            var songs = PlaylistPaging.append(
                loaded = emptyList(),
                page = first.items.map { it.toPlaylistSong(serviceId, first.uploaderName) }
            ) { it.url }
            var next = first.nextPage
            while (next != null && PlaylistPaging.hasMore(songs.size, true)) {
                val page = search.loadMorePlaylist(serviceId, url, next)
                songs = PlaylistPaging.append(
                    loaded = songs,
                    page = page.items.map { it.toPlaylistSong(serviceId, first.uploaderName) }
                ) { it.url }
                next = page.nextPage
            }
            RemotePlaylistSnapshot(
                name = first.name,
                songs = songs
            )
        }

    private fun StreamInfoItem.toPlaylistSong(serviceId: Int, listUploader: String): SearchSong {
        val song = SearchSong(
            serviceId = serviceId,
            url = url,
            title = name.orEmpty().ifBlank { appContext.getString(R.string.pm_untitled_song) },
            artist = uploaderName.orEmpty(),
            durationMs = if (duration > 0) duration * 1000 else 0,
            thumbnailUrl = thumbnailUrl
        )
        return if (song.artist.isBlank()) song.copy(artist = listUploader) else song
    }

    private companion object {
        const val TAG = "MusicSearch"
    }
}
