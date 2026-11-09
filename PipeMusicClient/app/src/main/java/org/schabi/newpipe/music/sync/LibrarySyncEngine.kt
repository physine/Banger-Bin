package org.schabi.newpipe.music.sync

/** A file read from the remote store together with the version needed to replace it. */
class RemoteFile(val content: ByteArray, val version: String)

/** The remote file changed between reading and writing it. */
class SyncConflictException(message: String = "Remote sync file changed") : Exception(message)

/** Where the sync document lives (the GitHub repository in the app, a fake in tests). */
interface SyncRemoteStore {
    /** Returns null when the sync file does not exist yet. */
    suspend fun read(): RemoteFile?

    /**
     * Replaces the file when its version is still [expectedVersion] (null: the file must not
     * exist yet) and returns the new version.
     *
     * @throws SyncConflictException when the file changed in the meantime
     */
    suspend fun write(content: ByteArray, expectedVersion: String?): String
}

/** The playlists and favourites on this device. */
interface SyncLocalStore {
    /** Current library. Every playlist carries its sync uid. */
    suspend fun read(): SyncLibrary

    /** Gives local playlists a different sync uid (local uid -> new uid). */
    suspend fun rebind(remap: Map<String, String>)

    /** Turns the device library from [current] into [target]. */
    suspend fun apply(current: SyncLibrary, target: SyncLibrary)
}

/** The library as of the last successful sync on this device. */
interface SyncBaseStore {
    fun loadBase(): SyncLibrary?
    fun saveBase(library: SyncLibrary, remoteVersion: String?)
}

/**
 * One sync run: read the remote file, merge it with this device's library, upload the result
 * when the remote file differs and update the device when the local library differs.
 *
 * The upload happens before anything changes on the device. A concurrent upload from another
 * device makes the conditional write fail; the whole run then starts again from fresh data, so
 * changes from both devices end up merged.
 */
class LibrarySyncEngine(
    private val local: SyncLocalStore,
    private val remote: SyncRemoteStore,
    private val baseStore: SyncBaseStore,
    private val clientName: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAttempts: Int = 4
) {

    suspend fun sync(): SyncReport {
        var lastConflict: SyncConflictException? = null
        repeat(maxAttempts) {
            try {
                return syncOnce()
            } catch (conflict: SyncConflictException) {
                lastConflict = conflict
            }
        }
        throw lastConflict ?: SyncConflictException()
    }

    private suspend fun syncOnce(): SyncReport {
        val remoteFile = remote.read()
        val remoteLibrary = remoteFile?.let { SyncCodec.decode(it.content) }
        val base = baseStore.loadBase()
        var localLibrary = local.read().normalized()

        val remap = SyncMerger.adoptRemoteIds(base, localLibrary, remoteLibrary)
        if (remap.isNotEmpty()) {
            local.rebind(remap)
            localLibrary = localLibrary.withUids(remap).normalized()
        }

        val merged = SyncMerger.merge(base, localLibrary, remoteLibrary)
        var version = remoteFile?.version
        val upload = !merged.sameContent(remoteLibrary)
        if (upload) {
            version = remote.write(SyncCodec.encode(merged, clock(), clientName), remoteFile?.version)
        }
        val changedLocal = !merged.sameContent(localLibrary)
        if (changedLocal) {
            local.apply(localLibrary, merged)
        }
        baseStore.saveBase(merged, version)
        return SyncReport(
            uploaded = upload,
            changedLocal = changedLocal,
            playlistCount = merged.playlists.size,
            trackCount = merged.trackCount,
            favoriteCount = merged.favorites.size,
            finishedAt = clock()
        )
    }
}
