package org.schabi.newpipe.music.sync

/**
 * A remote song as it is stored in the sync file. Only streamed songs are synced: local files
 * only exist on the device that imported them.
 */
data class SyncTrack(
    val serviceId: Int,
    val url: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0,
    val thumbnailUrl: String? = null
) {
    /** Identity of the song across devices; matches the stream identity of the local database. */
    val key: String get() = "$serviceId|$url"
}

data class SyncPlaylist(
    /** Random id shared by every device, independent of the local database row id. */
    val uid: String,
    val name: String,
    val createdAt: Long,
    val tracks: List<SyncTrack>
) {
    val trackKeys: List<String> get() = tracks.map { it.key }
}

/** Everything that is synced: the user's playlists and the favourite songs. */
data class SyncLibrary(
    val playlists: List<SyncPlaylist> = emptyList(),
    val favorites: List<SyncTrack> = emptyList()
) {
    val trackCount: Int get() = playlists.sumOf { it.tracks.size }

    /**
     * Stable form: playlists ordered by creation time, duplicate playlists and duplicate songs
     * inside one list removed (the first occurrence wins).
     */
    fun normalized(): SyncLibrary = SyncLibrary(
        playlists = playlists
            .distinctBy { it.uid }
            .map { it.copy(tracks = it.tracks.distinctBy(SyncTrack::key)) }
            .sortedWith(compareBy<SyncPlaylist> { it.createdAt }.thenBy { it.uid }),
        favorites = favorites.distinctBy(SyncTrack::key)
    )

    /**
     * What decides whether two libraries differ: playlist ids, names and song order, and the set
     * of favourites. Song metadata and timestamps are ignored so that a renamed video title on one
     * device does not cause endless uploads.
     */
    fun fingerprint(): Fingerprint = Fingerprint(
        playlists = playlists
            .map { PlaylistFingerprint(it.uid, it.name, it.tracks.map(SyncTrack::key).distinct()) }
            .sortedBy { it.uid },
        favorites = favorites.map(SyncTrack::key).toSortedSet().toList()
    )

    fun sameContent(other: SyncLibrary?): Boolean = other != null && fingerprint() == other.fingerprint()

    fun withUids(remap: Map<String, String>): SyncLibrary {
        if (remap.isEmpty()) {
            return this
        }
        return copy(playlists = playlists.map { p -> remap[p.uid]?.let { p.copy(uid = it) } ?: p })
    }

    data class PlaylistFingerprint(val uid: String, val name: String, val keys: List<String>)

    data class Fingerprint(
        val playlists: List<PlaylistFingerprint>,
        val favorites: List<String>
    )
}

/** What one sync run did, shown in the sync screen. */
data class SyncReport(
    val uploaded: Boolean,
    val changedLocal: Boolean,
    val playlistCount: Int,
    val trackCount: Int,
    val favoriteCount: Int,
    val finishedAt: Long
)
