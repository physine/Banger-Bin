package org.schabi.newpipe.music.sync

/**
 * Three-way merge of the synced library.
 *
 * `base` is the library as it was after the last successful sync on this device, `local` is the
 * library on this device now and `remote` is the library currently stored in the repository.
 * Comparing both sides with the base tells additions apart from deletions, so a song removed on
 * one device is removed everywhere instead of being brought back by the other device.
 *
 * Rules:
 * - changes made on only one side are taken as they are;
 * - songs added on either side are kept, songs removed on either side are removed;
 * - when one side deletes a playlist that the other side changed, the changed playlist is kept;
 * - with no base (first sync on this device) nothing is deleted: both sides are united;
 * - with no remote file the local library is uploaded as it is.
 */
object SyncMerger {

    fun merge(base: SyncLibrary?, local: SyncLibrary, remote: SyncLibrary?): SyncLibrary {
        val localLib = local.normalized()
        if (remote == null) {
            return localLib
        }
        val remoteLib = remote.normalized()
        val baseLib = base?.normalized() ?: SyncLibrary()

        val basePlaylists = baseLib.playlists.associateBy { it.uid }
        val localPlaylists = localLib.playlists.associateBy { it.uid }
        val remotePlaylists = remoteLib.playlists.associateBy { it.uid }
        val uids = LinkedHashSet<String>().apply {
            addAll(remotePlaylists.keys)
            addAll(localPlaylists.keys)
        }

        val merged = uids.mapNotNull { uid ->
            val b = basePlaylists[uid]
            val l = localPlaylists[uid]
            val r = remotePlaylists[uid]
            when {
                l != null && r != null -> mergePlaylist(b, l, r)
                // Missing remotely: deleted there unless it is new here or changed here since.
                l != null -> if (b == null || changed(b, l)) l else null
                // Missing locally: deleted here unless it is new there or changed there since.
                r != null -> if (b == null || changed(b, r)) r else null
                else -> null
            }
        }
        return SyncLibrary(
            playlists = merged,
            favorites = mergeTracks(baseLib.favorites, localLib.favorites, remoteLib.favorites)
        ).normalized()
    }

    /**
     * Pairs playlists created independently on both sides under the same name, for example when
     * the app was reinstalled or when a second device already had playlists before it was
     * connected. Returns local uid -> remote uid for the playlists that should be treated as one.
     */
    fun adoptRemoteIds(
        base: SyncLibrary?,
        local: SyncLibrary,
        remote: SyncLibrary?
    ): Map<String, String> {
        if (remote == null) {
            return emptyMap()
        }
        val baseUids = base?.playlists?.mapTo(HashSet()) { it.uid }.orEmpty()
        val localUids = local.playlists.mapTo(HashSet()) { it.uid }
        val remoteUids = remote.playlists.mapTo(HashSet()) { it.uid }
        val remoteCandidates = remote.playlists
            .filter { it.uid !in baseUids && it.uid !in localUids }
            .sortedBy { it.createdAt }
            .groupByTo(LinkedHashMap()) { nameKey(it.name) }
        val remap = LinkedHashMap<String, String>()
        local.playlists
            .filter { it.uid !in baseUids && it.uid !in remoteUids }
            .sortedBy { it.createdAt }
            .forEach { playlist ->
                val candidates = remoteCandidates[nameKey(playlist.name)] ?: return@forEach
                if (candidates.isNotEmpty()) {
                    remap[playlist.uid] = candidates.removeAt(0).uid
                }
            }
        return remap
    }

    private fun nameKey(name: String): String = name.trim().lowercase()

    private fun changed(base: SyncPlaylist, current: SyncPlaylist): Boolean =
        base.name != current.name || base.trackKeys != current.trackKeys

    private fun mergePlaylist(base: SyncPlaylist?, local: SyncPlaylist, remote: SyncPlaylist): SyncPlaylist {
        val name = if (base != null && local.name == base.name) remote.name else local.name
        val createdAt = listOf(local.createdAt, remote.createdAt).filter { it > 0 }.minOrNull() ?: 0
        return SyncPlaylist(
            uid = local.uid,
            name = name,
            createdAt = createdAt,
            tracks = mergeTracks(base?.tracks.orEmpty(), local.tracks, remote.tracks)
        )
    }

    /**
     * Merges one ordered song list. The order of the side that changed is kept (this device's
     * order when both changed); songs only the other side added are inserted before the song
     * that follows them on that side, or at the end when nothing known follows them.
     */
    fun mergeTracks(
        base: List<SyncTrack>,
        local: List<SyncTrack>,
        remote: List<SyncTrack>
    ): List<SyncTrack> {
        val baseKeys = base.mapTo(HashSet()) { it.key }
        val localByKey = local.associateBy { it.key }
        val remoteByKey = remote.associateBy { it.key }

        fun keep(key: String): Boolean {
            val inLocal = key in localByKey
            val inRemote = key in remoteByKey
            return inLocal && inRemote || (inLocal || inRemote) && key !in baseKeys
        }

        fun pick(key: String): SyncTrack {
            val r = remoteByKey[key]
            val l = localByKey[key]
            return when {
                r != null && r.title.isNotBlank() -> r
                l != null -> l
                else -> r!!
            }
        }

        val localUnchanged = local.map { it.key }.distinct() == base.map { it.key }.distinct()
        val primary = if (localUnchanged) remote else local
        val secondary = if (localUnchanged) local else remote

        val result = ArrayList<SyncTrack>(maxOf(local.size, remote.size))
        val present = HashSet<String>()
        primary.forEach { track ->
            if (keep(track.key) && present.add(track.key)) {
                result.add(pick(track.key))
            }
        }
        secondary.forEachIndexed { index, track ->
            if (!keep(track.key) || track.key in present) {
                return@forEachIndexed
            }
            // Anchor to the next song that both lists share, so that songs appended on the
            // other side stay at the end and songs inserted in the middle stay in place.
            var insertAt = result.size
            for (next in index + 1 until secondary.size) {
                val found = result.indexOfFirst { it.key == secondary[next].key }
                if (found >= 0) {
                    insertAt = found
                    break
                }
            }
            result.add(insertAt, pick(track.key))
            present.add(track.key)
        }
        return result
    }
}
