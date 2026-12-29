package org.schabi.newpipe.music

import android.content.Context
import org.schabi.newpipe.music.data.MusicAccountManager
import org.schabi.newpipe.music.data.MusicPreferences
import org.schabi.newpipe.music.data.MusicRepository
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.library.AudioFileRepository
import org.schabi.newpipe.music.data.library.LibraryQueryRepository
import org.schabi.newpipe.music.data.library.PlaylistRepository
import org.schabi.newpipe.music.data.library.TrackRepository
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
    lateinit var sync: GitHubSyncManager
        private set
    lateinit var linkedPlaylists: LinkedPlaylistSyncer
        private set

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
            sync = GitHubSyncManager(appContext, database, repository)
            linkedPlaylists = LinkedPlaylistSyncer(appContext, search, repository)
            initialized = true
        }
    }

    val isReady: Boolean get() = initialized
}
