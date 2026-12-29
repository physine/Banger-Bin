package org.schabi.newpipe.music.linked

/** One membership row of a remote-linked playlist. */
data class LinkedPlaylistEntry(
    val trackId: Long,
    val remoteManaged: Boolean
)

/**
 * Pure merge rules for linked playlists. Remote songs are mirrored in remote order; songs the
 * user added by hand are kept after them, so a refresh never silently deletes manual additions.
 */
object LinkedPlaylistMerge {

    fun merge(
        remoteTrackIds: List<Long>,
        existing: List<LinkedPlaylistEntry>
    ): List<LinkedPlaylistEntry> {
        val result = ArrayList<LinkedPlaylistEntry>()
        val seen = HashSet<Long>()
        for (trackId in remoteTrackIds) {
            if (seen.add(trackId)) {
                result.add(LinkedPlaylistEntry(trackId, remoteManaged = true))
            }
        }
        for (entry in existing) {
            if (!entry.remoteManaged && seen.add(entry.trackId)) {
                result.add(LinkedPlaylistEntry(entry.trackId, remoteManaged = false))
            }
        }
        return result
    }

    /**
     * Follow the remote title while the local playlist still has its previous remote name. A
     * manual rename is preserved across later refreshes.
     */
    fun resolveName(
        localName: String,
        previousRemoteName: String?,
        newRemoteName: String
    ): String {
        val remote = newRemoteName.trim()
        if (remote.isEmpty()) {
            return localName
        }
        val previous = previousRemoteName?.trim().orEmpty()
        return if (previous.isEmpty() || localName == previous) remote else localName
    }
}
