package org.schabi.newpipe.music

import android.annotation.SuppressLint
import android.content.Context
import org.schabi.newpipe.music.data.MusicAccountManager
import org.schabi.newpipe.music.data.MusicPreferences
import org.schabi.newpipe.music.data.MusicRepository
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.library.AudioFileRepository
import org.schabi.newpipe.music.data.library.LibraryQueryRepository
import org.schabi.newpipe.music.data.library.PlaylistRepository
import org.schabi.newpipe.music.data.library.TrackRepository
import org.schabi.newpipe.music.commands.AlbumCatalog
import org.schabi.newpipe.music.commands.CommandEngine
import org.schabi.newpipe.music.discovery.DiscoveryRepository
import org.schabi.newpipe.music.discovery.LastFmKeyStore
import org.schabi.newpipe.music.enrichment.DeepSeekKeyStore
import org.schabi.newpipe.music.linked.LinkedPlaylistSyncer
import org.schabi.newpipe.music.stream.MusicSearchRepository
import org.schabi.newpipe.music.sync.GitHubSyncManager

/**
 * Small manual dependency container. The app deliberately avoids a DI framework so that the
 * music layer stays easy to follow and boots quickly.
 */
object MusicGraph {

    @Volatile
    private var initialized = false

    lateinit var database: MusicDatabase
        private set
    lateinit var repository: MusicRepository
        private set
    lateinit var tracks: TrackRepository
        private set
    lateinit var audioFiles: AudioFileRepository
        private set
    lateinit var playlists: PlaylistRepository
        private set
    lateinit var library: LibraryQueryRepository
        private set
    lateinit var preferences: MusicPreferences
        private set
    lateinit var search: MusicSearchRepository
        private set
    lateinit var accounts: MusicAccountManager
        private set
    lateinit var deepseekKeys: DeepSeekKeyStore
        private set
    lateinit var lastfmKeys: LastFmKeyStore
        private set
    lateinit var sync: GitHubSyncManager
        private set
    lateinit var linkedPlaylists: LinkedPlaylistSyncer
        private set
    @SuppressLint("StaticFieldLeak") // Holds the application context for the process-wide cache.
    lateinit var discovery: DiscoveryRepository
        private set
    @SuppressLint("StaticFieldLeak") // Holds the application context for the command engine.
    lateinit var commands: CommandEngine
        private set
    val albumCatalog: AlbumCatalog by lazy { AlbumCatalog() }

    fun init(context: Context) {
        if (initialized) {
            return
        }
        synchronized(this) {
            if (initialized) {
                return
            }
            val appContext = context.applicationContext
            database = MusicDatabase.getInstance(appContext)
            repository = MusicRepository(appContext, database)
            tracks = TrackRepository(database)
            audioFiles = AudioFileRepository(database)
            playlists = PlaylistRepository(database)
            library = LibraryQueryRepository(database)
            preferences = MusicPreferences(appContext)
            search = MusicSearchRepository(appContext)
            accounts = MusicAccountManager(appContext)
            deepseekKeys = DeepSeekKeyStore(appContext)
            lastfmKeys = LastFmKeyStore(appContext)
            sync = GitHubSyncManager(appContext, database, repository)
            linkedPlaylists = LinkedPlaylistSyncer(appContext, search, repository)
            discovery = DiscoveryRepository(
                context = appContext,
                db = database,
                search = search,
                preferences = preferences,
                deepSeekKeyStore = deepseekKeys,
                lastFmKeyStore = lastfmKeys
            )
            commands = CommandEngine(
                context = appContext,
                db = database,
                repository = repository,
                search = search,
                preferences = preferences,
                keyStore = deepseekKeys,
                discovery = discovery,
                albumCatalog = albumCatalog
            )
            initialized = true
        }
    }

    val isReady: Boolean get() = initialized
}
