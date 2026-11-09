package org.schabi.newpipe.music.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.sync.ConnectResult
import org.schabi.newpipe.music.sync.GitHubSyncManager
import org.schabi.newpipe.music.sync.GitHubSyncState
import org.schabi.newpipe.music.sync.SyncErrorKind

data class GitHubConnectUiState(
    val connecting: Boolean = false,
    /** Error of the last connect attempt; null when it worked or none was made. */
    val error: SyncErrorKind? = null,
    val tokenMissing: Boolean = false,
    val result: ConnectResult.Connected? = null
)

/**
 * Form state of the GitHub connection. The token typed by the user only lives in memory and is
 * handed to [GitHubSyncManager], which stores it encrypted.
 */
class GitHubSyncViewModel : ViewModel() {

    private val manager get() = MusicGraph.sync

    val sync: StateFlow<GitHubSyncState> get() = manager.state

    private val _connect = MutableStateFlow(GitHubConnectUiState())
    val connect: StateFlow<GitHubConnectUiState> = _connect.asStateFlow()

    fun connect(token: String, repo: String) {
        if (_connect.value.connecting) {
            return
        }
        if (token.isBlank()) {
            _connect.value = GitHubConnectUiState(tokenMissing = true)
            return
        }
        _connect.value = GitHubConnectUiState(connecting = true)
        viewModelScope.launch {
            when (val result = manager.connect(token, repo)) {
                is ConnectResult.Connected -> _connect.value = GitHubConnectUiState(result = result)
                is ConnectResult.Failed -> _connect.value = GitHubConnectUiState(error = result.error)
            }
        }
    }

    fun clearConnectMessage() {
        _connect.update { it.copy(error = null, tokenMissing = false, result = null) }
    }

    fun syncNow() = manager.syncInBackground()

    fun setAutoSync(enabled: Boolean) = manager.setAutoSync(enabled)

    fun disconnect() {
        _connect.value = GitHubConnectUiState()
        manager.disconnect()
    }

    companion object {
        const val DEFAULT_REPO = GitHubSyncManager.DEFAULT_REPO
    }
}
