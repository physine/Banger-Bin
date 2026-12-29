package org.schabi.newpipe.music.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.schabi.newpipe.BuildConfig
import org.schabi.newpipe.R
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.data.MusicLocale
import org.schabi.newpipe.music.data.MusicRepository
import org.schabi.newpipe.music.data.db.MusicDatabase
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class SyncErrorKind {
    TOKEN_INVALID,
    NO_PERMISSION,
    REPO_NOT_FOUND,
    INVALID_REPO_NAME,
    RATE_LIMITED,
    NETWORK,
    SERVER,
    CONFLICT,
    UNSUPPORTED_FORMAT,
    INVALID_DATA,
    KEYSTORE,
    UNKNOWN;

    companion object {
        fun of(error: Throwable): SyncErrorKind = when (error) {
            is GitHubAuthException -> TOKEN_INVALID
            is GitHubPermissionException -> NO_PERMISSION
            is GitHubNotFoundException -> REPO_NOT_FOUND
            is GitHubRateLimitException -> RATE_LIMITED
            is GitHubException -> SERVER
            is SyncConflictException -> CONFLICT
            is UnsupportedSyncFormatException -> UNSUPPORTED_FORMAT
            is InvalidSyncDataException -> INVALID_DATA
            is IOException -> NETWORK
            else -> UNKNOWN
        }
    }
}

data class GitHubSyncConfig(
    val login: String,
    val owner: String,
    val repo: String,
    val branch: String,
    val isPrivate: Boolean,
    val autoSync: Boolean
) {
    val fullName: String get() = "$owner/$repo"
}

data class GitHubSyncState(
    val config: GitHubSyncConfig? = null,
    val running: Boolean = false,
    val lastSyncAt: Long = 0,
    val lastReport: SyncReport? = null,
    val lastError: SyncErrorKind? = null
) {
    val configured: Boolean get() = config != null
}

sealed interface ConnectResult {
    data class Connected(
        val repo: String,
        val created: Boolean,
        val isPrivate: Boolean,
        val syncError: SyncErrorKind?
    ) : ConnectResult

    data class Failed(val error: SyncErrorKind) : ConnectResult
}

/**
 * Owns the GitHub sync feature: the encrypted token, the chosen repository, the sync status
 * shown in the UI and the automatic syncs (on start, after local changes and when coming back to
 * the app). Only one sync runs at a time.
 */
@OptIn(FlowPreview::class)
class GitHubSyncManager(
    context: Context,
    private val db: MusicDatabase,
    private val repository: MusicRepository
) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val tokens = SecureTokenStore(appContext)
    private val stateStore = SyncStateStore(File(appContext.filesDir, "sync"))
    private val localStore = RoomSyncLocalStore(db, repository, stateStore) {
        MusicLocale.localized(appContext).getString(R.string.pm_unnamed_playlist)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var watcher: Job? = null

    private val _state = MutableStateFlow(
        GitHubSyncState(
            config = readConfig(),
            lastSyncAt = prefs.getLong(KEY_LAST_SYNC, 0),
            lastError = prefs.getString(KEY_LAST_ERROR, null)
                ?.let { runCatching { SyncErrorKind.valueOf(it) }.getOrNull() }
        )
    )
    val state: StateFlow<GitHubSyncState> = _state.asStateFlow()

    /** Checks a token and returns the GitHub user it belongs to. */
    suspend fun verifyToken(token: String): Result<String> = try {
        Result.success(GitHubClient(normalizeInput(token)).currentUser())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Token check failed: ${SyncErrorKind.of(e)}")
        Result.failure(e)
    }

    /**
     * Stores the token and the repository (created as a private repository when it does not
     * exist yet) and runs the first sync, which unites this device's library with the remote one.
     */
    suspend fun connect(token: String, repoInput: String): ConnectResult {
        val clean = normalizeInput(token)
        val outcome = mutex.withLock {
            try {
                val client = GitHubClient(clean)
                val login = client.currentUser()
                val ref = GitHubRepoRef.parse(repoInput.ifBlank { DEFAULT_REPO }, login)
                    ?: return@withLock ConnectResult.Failed(SyncErrorKind.INVALID_REPO_NAME)
                var created = false
                val repo = client.repository(ref.owner, ref.name) ?: run {
                    if (!ref.owner.equals(login, ignoreCase = true)) {
                        return@withLock ConnectResult.Failed(SyncErrorKind.REPO_NOT_FOUND)
                    }
                    created = true
                    client.createRepository(ref.name, REPO_DESCRIPTION)
                }
                if (!repo.canPush) {
                    return@withLock ConnectResult.Failed(SyncErrorKind.NO_PERMISSION)
                }
                if (!tokens.write(clean)) {
                    return@withLock ConnectResult.Failed(SyncErrorKind.KEYSTORE)
                }
                // A new connection starts without a merge base, so nothing is deleted on either
                // side by the first sync.
                stateStore.clear()
                val config = GitHubSyncConfig(
                    login = login,
                    owner = repo.owner,
                    repo = repo.name,
                    branch = repo.defaultBranch,
                    isPrivate = repo.isPrivate,
                    autoSync = _state.value.config?.autoSync ?: true
                )
                prefs.edit().remove(KEY_LAST_SYNC).remove(KEY_LAST_ERROR).commit()
                writeConfig(config)
                _state.update { GitHubSyncState(config = config) }
                Log.i(TAG, "Connected sync repository (created=$created)")
                ConnectResult.Connected(repo.fullName, created, repo.isPrivate, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val kind = SyncErrorKind.of(e)
                Log.w(TAG, "Connect failed: $kind")
                ConnectResult.Failed(kind)
            }
        }
        if (outcome !is ConnectResult.Connected) {
            return outcome
        }
        val error = sync().exceptionOrNull()?.let(SyncErrorKind::of)
        return outcome.copy(syncError = error)
    }

    /** Runs a sync now; failures are reported through [state]. */
    suspend fun sync(retryOnNetworkError: Boolean = true): Result<SyncReport> =
        mutex.withLock { syncLocked(retryOnNetworkError) }

    fun syncInBackground() {
        scope.launch { sync() }
    }

    fun setAutoSync(enabled: Boolean) {
        val config = _state.value.config ?: return
        val updated = config.copy(autoSync = enabled)
        writeConfig(updated)
        _state.update { it.copy(config = updated) }
        if (enabled) {
            syncInBackground()
        }
    }

    /** Removes the token and the sync bookkeeping. Playlists stay on the device and on GitHub. */
    fun disconnect() {
        scope.launch {
            mutex.withLock {
                tokens.clear()
                stateStore.clear()
                prefs.edit().clear().commit()
                _state.value = GitHubSyncState()
                WorkManager.getInstance(appContext).cancelUniqueWork(RETRY_WORK)
                Log.i(TAG, "Sync disconnected")
            }
        }
    }

    /** Starts the automatic sync: once now, and again whenever playlists or favourites change. */
    fun start() {
        if (watcher != null) {
            return
        }
        watcher = scope.launch {
            combine(db.playlistDao().observeSyncRows(), db.trackDao().observeFavoriteIds()) { rows, favs ->
                rows to favs
            }
                .distinctUntilChanged()
                .drop(1)
                .debounce(CHANGE_DEBOUNCE_MS)
                .collect { syncIfLocalChanged() }
        }
        if (autoSyncAllowed()) {
            syncInBackground()
        }
    }

    /** Pulls remote changes when the app comes back and the last sync is a while ago. */
    fun onAppForeground() {
        val state = _state.value
        if (autoSyncAllowed() && !state.running &&
            System.currentTimeMillis() - state.lastSyncAt > FOREGROUND_INTERVAL_MS
        ) {
            syncInBackground()
        }
    }

    private suspend fun syncIfLocalChanged() {
        if (!autoSyncAllowed()) {
            return
        }
        mutex.withLock {
            val changed = try {
                !localStore.read().sameContent(stateStore.loadBase())
            } catch (e: Exception) {
                true
            }
            if (changed) {
                syncLocked()
            }
        }
    }

    private fun autoSyncAllowed(): Boolean {
        val state = _state.value
        // A rejected token keeps failing until the user fixes it; don't hammer GitHub with it.
        return state.config?.autoSync == true && state.lastError != SyncErrorKind.TOKEN_INVALID
    }

    private suspend fun syncLocked(retryOnNetworkError: Boolean = true): Result<SyncReport> {
        val config = _state.value.config
            ?: return Result.failure(IllegalStateException("Sync not configured"))
        val token = tokens.read()
        if (token == null) {
            finish(null, SyncErrorKind.KEYSTORE)
            return Result.failure(IllegalStateException("Token unavailable"))
        }
        _state.update { it.copy(running = true) }
        return try {
            val engine = LibrarySyncEngine(
                local = localStore,
                remote = GitHubRemoteStore(
                    GitHubClient(token),
                    config.owner,
                    config.repo,
                    config.branch
                ),
                baseStore = stateStore,
                clientName = "Banger Bin ${BuildConfig.VERSION_NAME}"
            )
            val report = engine.sync()
            Log.i(TAG, "Sync done (uploaded=${report.uploaded}, local=${report.changedLocal})")
            finish(report, null)
            Result.success(report)
        } catch (e: CancellationException) {
            _state.update { it.copy(running = false) }
            throw e
        } catch (e: Exception) {
            val kind = SyncErrorKind.of(e)
            Log.w(TAG, "Sync failed: $kind")
            finish(null, kind)
            if (retryOnNetworkError &&
                (kind == SyncErrorKind.NETWORK || kind == SyncErrorKind.SERVER)
            ) {
                scheduleRetry()
            }
            Result.failure(e)
        }
    }

    private fun finish(report: SyncReport?, error: SyncErrorKind?) {
        val edit = prefs.edit()
        if (report != null) {
            edit.putLong(KEY_LAST_SYNC, report.finishedAt)
        }
        if (error != null) {
            edit.putString(KEY_LAST_ERROR, error.name)
        } else {
            edit.remove(KEY_LAST_ERROR)
        }
        edit.apply()
        _state.update {
            it.copy(
                running = false,
                lastSyncAt = report?.finishedAt ?: it.lastSyncAt,
                lastReport = report ?: it.lastReport,
                lastError = error
            )
        }
    }

    private fun scheduleRetry() {
        if (_state.value.config?.autoSync != true) {
            return
        }
        val request = OneTimeWorkRequestBuilder<GitHubSyncWorker>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setInitialDelay(1, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(appContext)
            .enqueueUniqueWork(RETRY_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    private fun readConfig(): GitHubSyncConfig? {
        val owner = prefs.getString(KEY_OWNER, null) ?: return null
        val repo = prefs.getString(KEY_REPO, null) ?: return null
        if (!tokens.hasToken()) {
            return null
        }
        return GitHubSyncConfig(
            login = prefs.getString(KEY_LOGIN, owner) ?: owner,
            owner = owner,
            repo = repo,
            branch = prefs.getString(KEY_BRANCH, "main") ?: "main",
            isPrivate = prefs.getBoolean(KEY_PRIVATE, true),
            autoSync = prefs.getBoolean(KEY_AUTO, true)
        )
    }

    private fun writeConfig(config: GitHubSyncConfig) {
        prefs.edit()
            .putString(KEY_LOGIN, config.login)
            .putString(KEY_OWNER, config.owner)
            .putString(KEY_REPO, config.repo)
            .putString(KEY_BRANCH, config.branch)
            .putBoolean(KEY_PRIVATE, config.isPrivate)
            .putBoolean(KEY_AUTO, config.autoSync)
            .commit()
    }

    companion object {
        private const val TAG = "MusicSync"
        private const val PREFS = "pipemusic_sync"
        private const val KEY_LOGIN = "login"
        private const val KEY_OWNER = "owner"
        private const val KEY_REPO = "repo"
        private const val KEY_BRANCH = "branch"
        private const val KEY_PRIVATE = "private"
        private const val KEY_AUTO = "auto_sync"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LAST_ERROR = "last_error"
        private const val RETRY_WORK = "pipemusic-github-sync-retry"
        private const val CHANGE_DEBOUNCE_MS = 5_000L
        private const val FOREGROUND_INTERVAL_MS = 10 * 60_000L

        const val DEFAULT_REPO = "pipemusic-sync"
        const val REPO_DESCRIPTION = "Banger Bin playlists and favourites (synced by the app)"

        /** Page that creates a classic token with the repo scope, prefilled. */
        const val TOKEN_URL =
            "https://github.com/settings/tokens/new?scopes=repo&description=Banger%20Bin%20sync"
    }
}

/** Retries a sync that failed for network reasons once a connection is available. */
class GitHubSyncWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        MusicGraph.init(applicationContext)
        val sync = MusicGraph.sync
        if (sync.state.value.config?.autoSync != true) {
            return Result.success()
        }
        val outcome = sync.sync(retryOnNetworkError = false)
        val error = outcome.exceptionOrNull()?.let(SyncErrorKind::of)
        return if ((error == SyncErrorKind.NETWORK || error == SyncErrorKind.SERVER) &&
            runAttemptCount < 5
        ) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}
