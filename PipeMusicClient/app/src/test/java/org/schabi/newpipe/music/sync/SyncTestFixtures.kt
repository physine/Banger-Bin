package org.schabi.newpipe.music.sync

fun track(id: String, service: Int = 0) = SyncTrack(
    serviceId = service,
    url = "https://example.com/watch?v=$id",
    title = "Song $id",
    artist = "Artist $id",
    durationMs = 1000L * id.length
)

fun playlist(uid: String, name: String, vararg ids: String, createdAt: Long = 1) =
    SyncPlaylist(uid, name, createdAt, ids.map { track(it) })

fun library(vararg playlists: SyncPlaylist, favorites: List<String> = emptyList()) =
    SyncLibrary(playlists.toList(), favorites.map { track(it) })

/** Short ids of the songs of a playlist, for readable assertions. */
fun SyncPlaylist.ids(): List<String> = tracks.map { it.url.substringAfter("v=") }

fun SyncLibrary.ids(uid: String): List<String>? = playlists.firstOrNull { it.uid == uid }?.ids()

fun SyncLibrary.favoriteIds(): Set<String> = favorites.mapTo(HashSet()) { it.url.substringAfter("v=") }

/** In-memory repository file with optimistic versioning, like the GitHub contents API. */
class FakeRemote : SyncRemoteStore {
    var content: ByteArray? = null
    var version = 0
    var writes = 0
    var reads = 0

    /** Runs once right before the next write, e.g. to simulate another device uploading. */
    var beforeNextWrite: (() -> Unit)? = null

    override suspend fun read(): RemoteFile? {
        reads++
        return content?.let { RemoteFile(it, "v$version") }
    }

    override suspend fun write(content: ByteArray, expectedVersion: String?): String {
        beforeNextWrite?.let {
            beforeNextWrite = null
            it()
        }
        val current = this.content?.let { "v$version" }
        if (current != expectedVersion) {
            throw SyncConflictException()
        }
        this.content = content
        version++
        writes++
        return "v$version"
    }

    fun library(): SyncLibrary? = content?.let { SyncCodec.decode(it) }

    fun put(library: SyncLibrary) {
        content = SyncCodec.encode(library, 0, "test")
        version++
    }
}

class FakeLocal(var library: SyncLibrary = SyncLibrary()) : SyncLocalStore {
    var applies = 0

    override suspend fun read(): SyncLibrary = library

    override suspend fun rebind(remap: Map<String, String>) {
        library = library.withUids(remap)
    }

    override suspend fun apply(current: SyncLibrary, target: SyncLibrary) {
        applies++
        library = target
    }
}

class FakeBase : SyncBaseStore {
    var base: SyncLibrary? = null
    var version: String? = null

    override fun loadBase(): SyncLibrary? = base

    override fun saveBase(library: SyncLibrary, remoteVersion: String?) {
        base = library
        version = remoteVersion
    }
}

/** One simulated phone: its own library and merge base, syncing against a shared remote. */
class Device(remote: SyncRemoteStore, initial: SyncLibrary = SyncLibrary()) {
    val local = FakeLocal(initial)
    val base = FakeBase()
    val engine = LibrarySyncEngine(local, remote, base, "test", clock = { 1000L })

    var library: SyncLibrary
        get() = local.library
        set(value) {
            local.library = value
        }

    suspend fun sync(): SyncReport = engine.sync()

    fun edit(transform: (SyncLibrary) -> SyncLibrary) {
        library = transform(library)
    }
}

fun SyncLibrary.addTo(uid: String, vararg ids: String) = copy(
    playlists = playlists.map { p ->
        if (p.uid == uid) p.copy(tracks = p.tracks + ids.map { track(it) }) else p
    }
)

fun SyncLibrary.removeFrom(uid: String, vararg ids: String) = copy(
    playlists = playlists.map { p ->
        if (p.uid == uid) p.copy(tracks = p.tracks.filter { t -> ids.none { t.url.endsWith("v=$it") } }) else p
    }
)

fun SyncLibrary.rename(uid: String, name: String) = copy(
    playlists = playlists.map { p -> if (p.uid == uid) p.copy(name = name) else p }
)

fun SyncLibrary.without(uid: String) = copy(playlists = playlists.filter { it.uid != uid })

fun SyncLibrary.with(playlist: SyncPlaylist) = copy(playlists = playlists + playlist)
