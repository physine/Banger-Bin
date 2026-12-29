package org.schabi.newpipe.music.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
import org.schabi.newpipe.music.data.db.DOWNLOAD_FAILED
import org.schabi.newpipe.music.data.db.DOWNLOAD_NONE
import org.schabi.newpipe.music.data.db.LocalFolderEntity
import org.schabi.newpipe.music.data.db.MetadataSource
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.PlayHistoryEntity
import org.schabi.newpipe.music.data.db.PlaylistEntity
import org.schabi.newpipe.music.data.db.PlaylistTrackEntity
import org.schabi.newpipe.music.data.db.PlaylistWithCount
import org.schabi.newpipe.music.data.db.SearchHistoryEntity
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.library.AudioFileRepository
import org.schabi.newpipe.music.data.library.TrackRepository
import org.schabi.newpipe.music.linked.LinkedPlaylistEntry
import org.schabi.newpipe.music.linked.LinkedPlaylistMerge
import java.io.File

/** Result of creating or refreshing a playlist that mirrors a remote playlist. */
data class LinkedPlaylistSave(
    val playlistId: Long,
    val name: String,
    val trackCount: Int,
    val created: Boolean
)

class MusicRepository(context: Context, private val db: MusicDatabase) {

    private val appContext = context.applicationContext
    private val trackDao = db.trackDao()
    private val playlistDao = db.playlistDao()
    private val historyDao = db.historyDao()
    private val searchHistoryDao = db.searchHistoryDao()
    private val localFolderDao = db.localFolderDao()
    private val audioFileDao = db.audioFileDao()
    private val audioFileRepository = AudioFileRepository(db)
    private val trackRepository = TrackRepository(db)

    val musicDir: File = File(appContext.filesDir, "music").apply { mkdirs() }
    val artworkDir: File = File(appContext.filesDir, "artwork").apply { mkdirs() }

    val allTracks: Flow<List<TrackEntity>> = trackDao.observeAll()
    val localTracks: Flow<List<TrackEntity>> = trackDao.observeLocal()
    val downloadedTracks: Flow<List<TrackEntity>> = trackDao.observeDownloaded()
    val favoriteTracks: Flow<List<TrackEntity>> = trackDao.observeFavorites()
    val recentlyPlayed: Flow<List<TrackEntity>> = trackDao.observeRecentlyPlayed(12)
    val recentlyAdded: Flow<List<TrackEntity>> = trackDao.observeRecentlyAdded(10)
    val stats = trackDao.observeStats()
    val playlists: Flow<List<PlaylistWithCount>> = playlistDao.observeAllWithCount()
    val recentSearches: Flow<List<SearchHistoryEntity>> = searchHistoryDao.observeRecent(12)
    val localFolders: Flow<List<LocalFolderEntity>> = localFolderDao.observeAll()

    fun searchTracks(query: String): Flow<List<TrackEntity>> = trackDao.search(query)

    fun track(id: Long): Flow<TrackEntity?> = trackDao.observeById(id)

    fun playlist(id: Long): Flow<PlaylistEntity?> = playlistDao.observeById(id)

    fun playlistTracks(playlistId: Long): Flow<List<TrackEntity>> =
        playlistDao.observeTracks(playlistId)

    suspend fun getTrack(id: Long): TrackEntity? = trackDao.getById(id)

    suspend fun setManualGenres(trackId: Long, names: List<String>) =
        trackRepository.setManualGenres(trackId, names)

    suspend fun getTracks(ids: List<Long>): List<TrackEntity> {
        if (ids.isEmpty()) {
            return emptyList()
        }
        val found = trackDao.getByIds(ids).associateBy { it.id }
        return ids.mapNotNull { found[it] }
    }

    fun streamIdentity(serviceId: Int, url: String): String = "stream|$serviceId|$url"

    /**
     * Returns the database row for a remote song, inserting it when it is seen for the first time.
     */
    suspend fun ensureStreamTrack(
        serviceId: Int,
        url: String,
        title: String,
        artist: String,
        durationMs: Long,
        thumbnailUrl: String?,
        /** The video's title for a part of a multi-part video; null keeps the stored album. */
        album: String? = null
    ): TrackEntity {
        val identity = streamIdentity(serviceId, url)
        val newAlbum = album?.takeIf { it.isNotBlank() }
        trackDao.findByIdentity(identity)?.let { existing ->
            val sourceTitle = title.trim()
            val currentRawTitle = existing.rawTitle.ifBlank { existing.title }
            val rawTitleChanged = sourceTitle.isNotEmpty() && sourceTitle != currentRawTitle
            val manual = existing.metadataSource == MetadataSource.MANUAL
            val enriched = existing.metadataSource == MetadataSource.DEEPSEEK ||
                !existing.cleanTitle.isNullOrBlank()
            val reset = rawTitleChanged && !manual
            val preserve = !reset && (manual || enriched)
            if (rawTitleChanged || !preserve &&
                (artist.isNotBlank() && artist != existing.artist ||
                    newAlbum != null && newAlbum != existing.album) ||
                existing.artworkUri == null && thumbnailUrl != null ||
                durationMs > 0 && durationMs != existing.durationMs
            ) {
                val updated = existing.copy(
                    rawTitle = if (sourceTitle.isNotEmpty()) sourceTitle else existing.rawTitle,
                    title = if (preserve) existing.title else sourceTitle.ifEmpty { existing.title },
                    cleanTitle = if (preserve) existing.cleanTitle else null,
                    primaryArtistName = if (preserve) existing.primaryArtistName else null,
                    artist = if (preserve) existing.artist else artist.ifBlank { existing.artist },
                    album = if (preserve) existing.album else (newAlbum ?: existing.album),
                    uploaderOrLabel = if (preserve) existing.uploaderOrLabel else null,
                    year = if (preserve) existing.year else null,
                    versionTagsJson = if (preserve) existing.versionTagsJson else "[]",
                    metadataSource = if (preserve) existing.metadataSource else null,
                    enrichedAt = if (preserve) existing.enrichedAt else 0,
                    needsReview = if (preserve) existing.needsReview else false,
                    needsEnrichment = if (preserve) existing.needsEnrichment else true,
                    metadataConfidence = if (preserve) existing.metadataConfidence else 0f,
                    durationMs = if (durationMs > 0) durationMs else existing.durationMs,
                    thumbnailUrl = thumbnailUrl ?: existing.thumbnailUrl,
                    artworkUri = existing.artworkUri ?: thumbnailUrl
                )
                if (updated != existing) {
                    trackDao.update(updated)
                    return trackRepository.ensureNormalizedMetadata(updated)
                }
            }
            return existing
        }
        val inserted = TrackEntity(
            identity = identity,
            type = TRACK_TYPE_STREAM,
            title = title,
            artist = artist,
            album = newAlbum.orEmpty(),
            durationMs = durationMs,
            artworkUri = thumbnailUrl,
            remoteUrl = url,
            serviceId = serviceId,
            thumbnailUrl = thumbnailUrl,
            addedAt = System.currentTimeMillis()
        )
        val id = trackRepository.insertTrack(inserted)
        return if (id > 0) {
            trackDao.getById(id) ?: inserted.copy(id = id)
        } else {
            trackDao.findByIdentity(identity) ?: inserted
        }
    }

    /** The existing row of a remote song, without creating one. */
    suspend fun findStreamTrack(serviceId: Int, url: String): TrackEntity? =
        trackDao.findByIdentity(streamIdentity(serviceId, url))

    suspend fun insertLocalTrack(track: TrackEntity): Long {
        val id = trackRepository.insertTrack(track)
        if (id > 0) {
            trackDao.getById(id)?.let { audioFileRepository.syncLegacyFile(it) }
        }
        return id
    }

    /**
     * Updates a local row after a rescan without losing its id, playlists, favourite or statistics.
     * When an old app-private copy is replaced by the in-place document, that copy is deleted;
     * user-owned documents are never touched by [deleteOwnedFile].
     */
    suspend fun replaceLocalTrack(existing: TrackEntity, updated: TrackEntity) {
        val sourceTitle = updated.title.trim()
        val currentRawTitle = existing.rawTitle.ifBlank { existing.title }
        val rawTitleChanged = sourceTitle.isNotEmpty() && sourceTitle != currentRawTitle
        val manual = existing.metadataSource == MetadataSource.MANUAL
        val enriched = existing.metadataSource == MetadataSource.DEEPSEEK ||
            !existing.cleanTitle.isNullOrBlank()
        val reset = rawTitleChanged && !manual
        val preserve = !reset && (manual || enriched)
        val merged = updated.copy(
            id = existing.id,
            rawTitle = if (sourceTitle.isNotEmpty()) sourceTitle else updated.rawTitle.ifBlank { updated.title },
            title = if (preserve) existing.title else updated.title,
            cleanTitle = if (preserve) existing.cleanTitle else null,
            primaryArtistName = if (preserve) existing.primaryArtistName else null,
            artist = if (preserve) existing.artist else updated.artist,
            album = if (preserve) existing.album else updated.album,
            uploaderOrLabel = if (preserve) existing.uploaderOrLabel else updated.uploaderOrLabel,
            year = if (preserve) existing.year else updated.year,
            versionTagsJson = if (preserve) existing.versionTagsJson else updated.versionTagsJson,
            metadataSource = if (preserve) existing.metadataSource else updated.metadataSource,
            enrichedAt = if (preserve) existing.enrichedAt else updated.enrichedAt,
            needsReview = if (preserve) existing.needsReview else updated.needsReview,
            needsEnrichment = if (preserve) existing.needsEnrichment else updated.needsEnrichment,
            metadataConfidence = if (preserve) existing.metadataConfidence else updated.metadataConfidence,
            addedAt = existing.addedAt,
            lastPlayedAt = existing.lastPlayedAt,
            playCount = existing.playCount,
            isFavorite = existing.isFavorite,
            canonicalAudioFileId = existing.canonicalAudioFileId ?: updated.canonicalAudioFileId,
            lyricsUri = existing.lyricsUri ?: updated.lyricsUri,
            createdAt = existing.createdAt.takeIf { it > 0 } ?: existing.addedAt
        )
        val normalized = trackRepository.ensureNormalizedMetadata(merged)
        if (existing.mediaUri != normalized.mediaUri) {
            deleteOwnedFile(existing.mediaUri)
        }
        if (existing.artworkUri != normalized.artworkUri) {
            deleteOwnedFile(existing.artworkUri)
        }
        trackDao.getById(normalized.id)?.let { audioFileRepository.syncLegacyFile(it) }
    }

    /**
     * Registers (or refreshes the name of) a scanned tree and returns a strictly newer scan token.
     * Every file seen during the scan records this token; files left behind keep an older one.
     */
    suspend fun beginLocalScan(
        treeUri: String,
        name: String,
        now: Long = System.currentTimeMillis()
    ): Long {
        val existing = localFolderDao.get(treeUri)
        val token = maxOf(now, (existing?.lastScannedAt ?: 0L) + 1L)
        localFolderDao.upsert(
            LocalFolderEntity(
                treeUri = treeUri,
                name = name.ifBlank { existing?.name.orEmpty() },
                addedAt = existing?.addedAt ?: now,
                lastScannedAt = existing?.lastScannedAt ?: 0L
            )
        )
        return token
    }

    suspend fun markLocalTrackSeen(id: Long, scanToken: Long) =
        trackDao.markLocalSeen(id, scanToken)

    /** Marks files of a completed scan that were not seen as missing; returns how many. */
    suspend fun finishLocalScan(treeUri: String, scanToken: Long): Int {
        val missing = trackDao.markLocalMissing(treeUri, scanToken)
        localFolderDao.setLastScanned(treeUri, scanToken)
        return missing
    }

    suspend fun localFolder(treeUri: String): LocalFolderEntity? = localFolderDao.get(treeUri)

    /**
     * Saves a song merged from several parts. A song merged earlier from the same parts is
     * replaced in place, keeping its playlists, favourite flag and play statistics.
     */
    suspend fun saveMergedTrack(track: TrackEntity): TrackEntity {
        val existing = trackDao.findByIdentity(track.identity)
        if (existing == null) {
            val id = trackRepository.insertTrack(track)
            if (id > 0) {
                val saved = trackDao.getById(id) ?: track.copy(id = id)
                audioFileRepository.syncLegacyFile(saved)
                return trackDao.getById(id) ?: saved
            }
            val raced = trackDao.findByIdentity(track.identity) ?: return track.copy(id = -1)
            return updateMergedTrack(raced, track)
        }
        return updateMergedTrack(existing, track)
    }

    private suspend fun updateMergedTrack(existing: TrackEntity, track: TrackEntity): TrackEntity {
        if (existing.mediaUri != track.mediaUri) {
            deleteOwnedFile(existing.mediaUri)
        }
        if (existing.artworkUri != track.artworkUri) {
            deleteOwnedFile(existing.artworkUri)
        }
        val sourceTitle = track.title.trim()
        val currentRawTitle = existing.rawTitle.ifBlank { existing.title }
        val rawTitleChanged = sourceTitle.isNotEmpty() && sourceTitle != currentRawTitle
        val manual = existing.metadataSource == MetadataSource.MANUAL
        val enriched = existing.metadataSource == MetadataSource.DEEPSEEK ||
            !existing.cleanTitle.isNullOrBlank()
        val reset = rawTitleChanged && !manual
        val preserve = !reset && (manual || enriched)
        val updated = track.copy(
            id = existing.id,
            rawTitle = if (sourceTitle.isNotEmpty()) sourceTitle else track.rawTitle.ifBlank { track.title },
            title = if (preserve) existing.title else track.title,
            cleanTitle = if (preserve) existing.cleanTitle else null,
            primaryArtistName = if (preserve) existing.primaryArtistName else null,
            artist = if (preserve) existing.artist else track.artist,
            album = if (preserve) existing.album else track.album,
            uploaderOrLabel = if (preserve) existing.uploaderOrLabel else track.uploaderOrLabel,
            year = if (preserve) existing.year else track.year,
            versionTagsJson = if (preserve) existing.versionTagsJson else track.versionTagsJson,
            metadataSource = if (preserve) existing.metadataSource else track.metadataSource,
            enrichedAt = if (preserve) existing.enrichedAt else track.enrichedAt,
            needsReview = if (preserve) existing.needsReview else track.needsReview,
            needsEnrichment = if (preserve) existing.needsEnrichment else track.needsEnrichment,
            metadataConfidence = if (preserve) existing.metadataConfidence else track.metadataConfidence,
            addedAt = existing.addedAt,
            lastPlayedAt = existing.lastPlayedAt,
            playCount = existing.playCount,
            isFavorite = existing.isFavorite,
            canonicalAudioFileId = existing.canonicalAudioFileId ?: track.canonicalAudioFileId,
            lyricsUri = existing.lyricsUri ?: track.lyricsUri,
            createdAt = existing.createdAt.takeIf { it > 0 } ?: existing.addedAt
        )
        val normalized = trackRepository.ensureNormalizedMetadata(updated)
        trackDao.getById(normalized.id)?.let { audioFileRepository.syncLegacyFile(it) }
        return trackDao.getById(normalized.id) ?: normalized
    }

    suspend fun updateTrack(track: TrackEntity) {
        trackRepository.ensureNormalizedMetadata(track)
    }

    suspend fun findBySourceUri(uri: String): TrackEntity? = trackDao.findBySourceUri(uri)

    suspend fun setFavorite(id: Long, favorite: Boolean) = trackDao.setFavorite(id, favorite)

    suspend fun setFavorites(ids: List<Long>, favorite: Boolean) {
        if (ids.isEmpty()) {
            return
        }
        trackDao.setFavorites(ids, favorite)
    }

    suspend fun setDownloadState(id: Long, state: Int, progress: Int, error: String?) =
        trackDao.updateDownloadState(id, state, progress, error)

    suspend fun activeDownloadTracks(): List<TrackEntity> = trackDao.getActiveDownloads()

    suspend fun completeDownload(
        id: Long,
        path: String,
        size: Long,
        mime: String?,
        artwork: String?,
        bitrateBps: Int = 0
    ) {
        trackDao.completeDownload(id, path, size, mime, artwork, bitrateBps.coerceAtLeast(0))
        trackDao.getById(id)?.let { audioFileRepository.syncLegacyFile(it) }
    }

    suspend fun recordPlayed(track: TrackEntity) {
        val now = System.currentTimeMillis()
        trackDao.markPlayed(track.id, now)
        historyDao.insert(PlayHistoryEntity(trackId = track.id, playedAt = now))
    }

    suspend fun createPlaylist(name: String): Long {
        val clean = name.trim().ifBlank { defaultPlaylistName() }
        return playlistDao.insert(PlaylistEntity(name = clean))
    }

    suspend fun renamePlaylist(id: Long, name: String) {
        playlistDao.rename(id, name.trim().ifBlank { defaultPlaylistName() }, System.currentTimeMillis())
    }

    suspend fun getPlaylist(id: Long): PlaylistEntity? = playlistDao.getById(id)

    suspend fun findLinkedPlaylist(remoteKey: String): PlaylistEntity? =
        playlistDao.findByRemoteKey(remoteKey)

    suspend fun linkedPlaylists(): List<PlaylistEntity> = playlistDao.getLinked()

    /**
     * Creates or refreshes the local playlist linked to a remote one. Remote entries are mirrored
     * in remote order; hand-added entries are kept after them. The playlist keeps the remote name
     * by default, but a manual local rename survives later refreshes. Everything happens in one
     * transaction so the playlist UI never observes a half-updated list.
     */
    suspend fun applyLinkedPlaylist(
        remoteKey: String,
        remoteServiceId: Int,
        remoteUrl: String,
        remoteName: String,
        tracks: List<TrackEntity>,
        now: Long = System.currentTimeMillis()
    ): LinkedPlaylistSave = db.withTransaction {
        val existing = playlistDao.findByRemoteKey(remoteKey)
        val trimmedRemote = remoteName.trim()
        val effectiveRemoteName = trimmedRemote.ifBlank {
            existing?.remoteName ?: existing?.name ?: defaultPlaylistName()
        }
        val localName = if (existing == null) {
            effectiveRemoteName
        } else {
            LinkedPlaylistMerge.resolveName(
                existing.name,
                existing.remoteName,
                effectiveRemoteName
            )
        }
        val playlistId = if (existing == null) {
            playlistDao.insert(
                PlaylistEntity(
                    name = localName,
                    createdAt = now,
                    updatedAt = now,
                    remoteKey = remoteKey,
                    remoteServiceId = remoteServiceId,
                    remoteUrl = remoteUrl,
                    remoteName = effectiveRemoteName,
                    lastSyncedAt = now
                )
            )
        } else {
            playlistDao.update(
                existing.copy(
                    name = localName,
                    updatedAt = now,
                    remoteKey = remoteKey,
                    remoteServiceId = remoteServiceId,
                    remoteUrl = remoteUrl,
                    remoteName = effectiveRemoteName,
                    lastSyncedAt = now
                )
            )
            existing.id
        }

        val entries = playlistDao.entries(playlistId)
        val merged = LinkedPlaylistMerge.merge(
            remoteTrackIds = tracks.map { it.id },
            existing = entries.map { LinkedPlaylistEntry(it.trackId, it.remoteManaged) }
        )
        val addedAt = entries.associate { it.trackId to it.addedAt }
        playlistDao.clearTracks(playlistId)
        merged.forEachIndexed { index, entry ->
            playlistDao.addTrack(
                PlaylistTrackEntity(
                    playlistId = playlistId,
                    trackId = entry.trackId,
                    position = index,
                    addedAt = addedAt[entry.trackId] ?: now,
                    remoteManaged = entry.remoteManaged
                )
            )
        }
        LinkedPlaylistSave(
            playlistId = playlistId,
            name = localName,
            trackCount = merged.size,
            created = existing == null
        )
    }

    private fun defaultPlaylistName(): String =
        MusicLocale.localized(appContext)
            .getString(org.schabi.newpipe.R.string.pm_unnamed_playlist)

    suspend fun deletePlaylist(id: Long) {
        playlistDao.clearTracks(id)
        playlistDao.delete(id)
    }

    suspend fun addToPlaylist(playlistId: Long, trackId: Long) {
        val position = playlistDao.maxPosition(playlistId) + 1
        playlistDao.addTrack(
            PlaylistTrackEntity(playlistId = playlistId, trackId = trackId, position = position)
        )
        playlistDao.touch(playlistId, System.currentTimeMillis())
    }

    suspend fun addAllToPlaylist(playlistId: Long, trackIds: List<Long>) {
        var position = playlistDao.maxPosition(playlistId)
        trackIds.forEach { trackId ->
            position += 1
            playlistDao.addTrack(
                PlaylistTrackEntity(
                    playlistId = playlistId,
                    trackId = trackId,
                    position = position
                )
            )
        }
        playlistDao.touch(playlistId, System.currentTimeMillis())
    }

    suspend fun removeFromPlaylist(playlistId: Long, trackId: Long) {
        playlistDao.removeTrack(playlistId, trackId)
        playlistDao.touch(playlistId, System.currentTimeMillis())
    }

    suspend fun movePlaylistTrack(playlistId: Long, trackId: Long, offset: Int) {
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
        playlistDao.touch(playlistId, System.currentTimeMillis())
    }

    suspend fun playlistSongs(playlistId: Long): List<TrackEntity> =
        playlistDao.getTracks(playlistId)

    suspend fun deleteTracks(tracks: List<TrackEntity>) {
        tracks.forEach { track ->
            if (track.type == TRACK_TYPE_STREAM) {
                deleteDownloadedMedia(track.mediaUri)
            } else {
                // In-place local documents are user files and are never deleted here; old
                // app-private copies created by pre-Phase-1 imports are cleaned up by this.
                deleteOwnedFile(track.mediaUri)
            }
            deleteOwnedFile(track.artworkUri)
            playlistDao.deleteEntriesForTrack(track.id)
        }
        trackDao.deleteByIds(tracks.map { it.id })
    }

    /**
     * Deletes the downloaded audio of remote songs but keeps their rows, so they stay in
     * playlists and can be downloaded again. Local songs are left alone.
     */
    suspend fun clearDownloads(ids: List<Long>) {
        getTracks(ids).filter { it.type == TRACK_TYPE_STREAM }.forEach { track ->
            deleteDownloadedMedia(track.mediaUri)
            if (track.artworkUri != track.thumbnailUrl) {
                deleteOwnedFile(track.artworkUri)
            }
            audioFileDao.deleteForTrack(track.id)
            trackDao.update(
                track.copy(
                    mediaUri = null,
                    fileSize = 0,
                    mimeType = null,
                    bitrateBps = 0,
                    artworkUri = track.thumbnailUrl,
                    downloadState = DOWNLOAD_NONE,
                    downloadProgress = 0,
                    downloadError = null,
                    canonicalAudioFileId = null,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    /**
     * Clears only the failure state of the picked downloads. The rows stay in the library and
     * playlists so they can be downloaded again; there is no downloaded file to remove.
     */
    suspend fun clearFailedDownloads(ids: List<Long>) {
        if (ids.isEmpty()) {
            return
        }
        getTracks(ids).filter { it.downloadState == DOWNLOAD_FAILED }.forEach { track ->
            trackDao.update(
                track.copy(
                    downloadState = DOWNLOAD_NONE,
                    downloadProgress = 0,
                    downloadError = null
                )
            )
        }
    }

    suspend fun clearPlayHistory() {
        historyDao.clear()
        trackDao.resetPlayStats()
    }

    suspend fun deleteAllSongs() {
        deleteTracks(trackDao.getByIds(trackDao.allIds()))
    }

    suspend fun recordSearch(query: String, serviceId: Int) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return
        }
        searchHistoryDao.insert(
            SearchHistoryEntity(query = clean, serviceId = serviceId)
        )
    }

    suspend fun clearSearchHistory() = searchHistoryDao.clear()

    suspend fun deleteSearchHistory(query: String, serviceId: Int) =
        searchHistoryDao.delete(query, serviceId)

    /**
     * The playable URI of a local file: an app-private file, a SAF document URI from an in-place
     * scan, or a document downloaded into a user-picked tree. Null means the audio is missing, so
     * callers must not silently fall back to a remote source for a local-only row.
     */
    fun localSourceUri(track: TrackEntity): Uri? {
        if (track.isMissing) {
            return null
        }
        val raw = track.mediaUri?.takeIf { it.isNotBlank() } ?: return null
        val uri = Uri.parse(raw)
        return when (uri.scheme?.lowercase()) {
            null, "" -> File(raw).takeIf { it.exists() }?.let(Uri::fromFile)
            "file" -> uri.path?.let(::File)?.takeIf { it.exists() }?.let(Uri::fromFile)
            "content" -> uri
            else -> null
        }
    }

    /** Local filesystem path, only for files that live in app-private storage. */
    fun localFile(track: TrackEntity): File? {
        if (track.isMissing) {
            return null
        }
        val path = track.mediaUri ?: return null
        if (!path.startsWith("/")) {
            return null
        }
        val file = File(path)
        return if (file.exists()) file else null
    }

    fun hasLocalSource(track: TrackEntity): Boolean = localSourceUri(track) != null

    fun isDownloaded(track: TrackEntity): Boolean =
        track.downloadState == DOWNLOAD_COMPLETED && hasLocalSource(track)

    /**
     * Deletes the audio of a downloaded stream. App-private files are only removed inside the
     * owned music directory; documents written into a user-picked SAF tree are removed through
     * the persisted tree grant. Rows of local, in-place documents never call this.
     */
    private fun deleteDownloadedMedia(path: String?) {
        if (path.isNullOrBlank()) {
            return
        }
        if (path.startsWith("content:")) {
            val uri = Uri.parse(path)
            runCatching {
                DocumentsContract.deleteDocument(appContext.contentResolver, uri)
            }.onFailure {
                runCatching { appContext.contentResolver.delete(uri, null, null) }
            }
            return
        }
        deleteOwnedFile(path)
    }

    /** Deletes a file only when it lives inside the app owned music/artwork directories. */
    private fun deleteOwnedFile(path: String?) {
        if (path.isNullOrBlank() || !path.startsWith("/")) {
            return
        }
        runCatching {
            val file = File(path).canonicalFile
            val allowed = listOf(musicDir.canonicalFile, artworkDir.canonicalFile)
            val inside = allowed.any { file.path.startsWith(it.path + File.separator) }
            if (inside && file.exists()) {
                file.delete()
            }
        }.onFailure { Log.w(TAG, "Could not delete ${fileSuffix(path)}", it) }
    }

    private fun fileSuffix(path: String): String = File(path).name.takeLast(8)

    companion object {
        private const val TAG = "MusicRepository"
    }
}
