package org.schabi.newpipe.music.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.commands.CommandAlbum
import org.schabi.newpipe.music.commands.CommandChoice
import org.schabi.newpipe.music.commands.CommandIntent
import org.schabi.newpipe.music.commands.CommandLibraryFilter
import org.schabi.newpipe.music.commands.CommandOutcome
import org.schabi.newpipe.music.commands.CommandParseOutcome
import org.schabi.newpipe.music.commands.CommandParams
import org.schabi.newpipe.music.commands.CommandPlan
import org.schabi.newpipe.music.commands.CommandPreparation
import org.schabi.newpipe.music.commands.CommandPreparationOutcome
import org.schabi.newpipe.music.commands.CommandSource
import org.schabi.newpipe.music.commands.CommandTranscriptSource
import org.schabi.newpipe.music.commands.CommandHistoryItem

sealed interface CommandUiState {
    data object Idle : CommandUiState
    data class Working(val message: String) : CommandUiState
    data class Error(val message: String) : CommandUiState
    data class Preview(
        val plan: CommandPlan,
        val source: CommandSource,
        val preparation: CommandPreparation,
        val previewText: String,
        val rawText: String,
        val transcriptSource: CommandTranscriptSource,
        val historyId: Long
    ) : CommandUiState
    data class Choose(
        val prompt: String,
        val choices: List<CommandChoice>
    ) : CommandUiState
    data class AlbumList(
        val artist: String,
        val albums: List<CommandAlbum>
    ) : CommandUiState
}

sealed interface CommandSnackbarAction {
    data object Undo : CommandSnackbarAction
    data class OpenPlaylist(val playlistId: Long) : CommandSnackbarAction
    data class OpenSearch(val query: String, val serviceId: Int?) : CommandSnackbarAction
    data class OpenLibrary(val filter: CommandLibraryFilter) : CommandSnackbarAction
}

sealed interface CommandUiEvent {
    data class OpenPlaylist(val playlistId: Long) : CommandUiEvent
    data class OpenSearch(val query: String, val serviceId: Int?) : CommandUiEvent
    data class OpenLibrary(val filter: CommandLibraryFilter) : CommandUiEvent
    data class ShowSnackbar(
        val message: String,
        val action: CommandSnackbarAction?
    ) : CommandUiEvent
    data object DismissSheet : CommandUiEvent
}

class CommandViewModel : ViewModel() {

    private val engine = MusicGraph.commands
    private val preferences = MusicGraph.preferences

    private val _state = MutableStateFlow<CommandUiState>(CommandUiState.Idle)
    val state: StateFlow<CommandUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<CommandUiEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    val history: StateFlow<List<CommandHistoryItem>> = engine.observeHistory(8)
        .map { list ->
            list.map { item ->
                CommandHistoryItem(
                    id = item.id,
                    rawText = item.rawText,
                    transcriptSource = runCatching {
                        CommandTranscriptSource.valueOf(item.transcriptSource)
                    }.getOrDefault(CommandTranscriptSource.TEXT),
                    executed = item.executed,
                    timestamp = item.timestamp
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val voiceEnabled: StateFlow<Boolean> = preferences.commandVoiceEnabled
    val aiEnabled: StateFlow<Boolean> = preferences.commandAiEnabled
    val confirmDestructive: StateFlow<Boolean> = preferences.commandConfirmDestructive

    private var commandJob: Job? = null
    private var pending: CommandUiState.Preview? = null
    private var pendingChoice: PendingChoice? = null
    private var pendingAlbums: PendingAlbums? = null
    private var lastUndo: (suspend () -> Unit)? = null

    private data class PendingChoice(
        val plan: CommandPlan,
        val historyId: Long,
        val prompt: String,
        val choices: List<CommandChoice>
    )

    private data class PendingAlbums(
        val artist: String,
        val albums: List<CommandAlbum>
    )

    fun submit(rawText: String, transcriptSource: CommandTranscriptSource) {
        val text = rawText.trim()
        if (text.isEmpty() || _state.value is CommandUiState.Working) {
            return
        }
        commandJob?.cancel()
        pendingAlbums = null
        _state.value = CommandUiState.Working("Thinking…")
        commandJob = viewModelScope.launch {
            try {
                val parsed = engine.parse(text)
                ensureActive()
                when (parsed) {
                    is CommandParseOutcome.Error -> {
                        _state.value = CommandUiState.Error(parsed.message)
                    }
                    is CommandParseOutcome.NeedsAi -> {
                        _state.value = CommandUiState.Error(parsed.message)
                    }
                    is CommandParseOutcome.Plan -> {
                        val plan = parsed.plan
                        val historyId = engine.recordHistory(text, transcriptSource, plan)
                        ensureActive()
                        if (engine.requiresConfirmation(plan)) {
                            _state.value = CommandUiState.Working("Preparing…")
                            val preparation = engine.prepare(plan) { message ->
                                if (isActive) {
                                    _state.value = CommandUiState.Working(message)
                                }
                            }
                            ensureActive()
                            when (preparation) {
                                is CommandPreparationOutcome.Failed -> {
                                    _state.value = CommandUiState.Error(preparation.message)
                                }
                                is CommandPreparationOutcome.Ready -> {
                                    val preview = CommandUiState.Preview(
                                        plan = plan,
                                        source = parsed.source,
                                        preparation = preparation.preparation,
                                        previewText = engine.previewText(
                                            plan,
                                            preparation.preparation
                                        ),
                                        rawText = text,
                                        transcriptSource = transcriptSource,
                                        historyId = historyId
                                    )
                                    pending = preview
                                    _state.value = preview
                                }
                            }
                        } else {
                            _state.value = CommandUiState.Working("Running…")
                            val result = engine.execute(plan) { message ->
                                if (isActive) {
                                    _state.value = CommandUiState.Working(message)
                                }
                            }
                            ensureActive()
                            if (result.choices.isNotEmpty()) {
                                showChoices(plan, historyId, result)
                            } else if (result.albums.isNotEmpty()) {
                                engine.markExecuted(historyId)
                                showAlbumList(plan, result)
                            } else {
                                engine.markExecuted(historyId)
                                handleOutcome(plan, result)
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.value = CommandUiState.Error(
                    "That command failed (${error.javaClass.simpleName})."
                )
            }
        }
    }

    fun confirm() {
        val preview = pending ?: return
        if (_state.value is CommandUiState.Working) {
            return
        }
        pending = null
        _state.value = CommandUiState.Working("Running…")
        commandJob = viewModelScope.launch {
            try {
                val result = engine.execute(preview.plan, preview.preparation) { message ->
                    if (isActive) {
                        _state.value = CommandUiState.Working(message)
                    }
                }
                ensureActive()
                if (result.choices.isNotEmpty()) {
                    showChoices(preview.plan, preview.historyId, result)
                } else if (result.albums.isNotEmpty()) {
                    engine.markExecuted(preview.historyId)
                    showAlbumList(preview.plan, result)
                } else {
                    engine.markExecuted(preview.historyId)
                    handleOutcome(preview.plan, result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.value = CommandUiState.Error(
                    "That command failed (${error.javaClass.simpleName})."
                )
            }
        }
    }

    fun choose(index: Int) {
        val choiceContext = pendingChoice ?: return
        val choice = choiceContext.choices.getOrNull(index) ?: return
        if (_state.value is CommandUiState.Working) {
            return
        }
        pendingChoice = null
        _state.value = CommandUiState.Working("Loading choice…")
        commandJob = viewModelScope.launch {
            try {
                val result = engine.executeChoice(choiceContext.plan, choice)
                ensureActive()
                engine.markExecuted(choiceContext.historyId)
                handleOutcome(choiceContext.plan, result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.value = CommandUiState.Error(
                    "That choice failed (${error.javaClass.simpleName})."
                )
            }
        }
    }

    fun cancel() {
        commandJob?.cancel()
        pending = null
        pendingChoice = null
        pendingAlbums = null
        _state.value = CommandUiState.Idle
    }

    fun reset() {
        commandJob?.cancel()
        pending = null
        pendingChoice = null
        pendingAlbums = null
        _state.value = CommandUiState.Idle
    }

    /** Downloads the ticked albums from a LIST_ALBUMS / album-picker result. */
    fun downloadAlbums(selectedIndices: List<Int>) {
        val context = pendingAlbums ?: return
        if (_state.value is CommandUiState.Working) {
            return
        }
        val chosen = selectedIndices
            .distinct()
            .sorted()
            .mapNotNull { index -> context.albums.getOrNull(index) }
        if (chosen.isEmpty()) {
            return
        }
        commandJob?.cancel()
        _state.value = CommandUiState.Working("Preparing downloads…")
        commandJob = viewModelScope.launch {
            try {
                val plan = CommandPlan(
                    intent = CommandIntent.DOWNLOAD_ALBUM,
                    params = CommandParams(
                        artist = context.artist,
                        albums = chosen.map { it.title },
                        rawCommand = "Download selected albums"
                    ),
                    confidence = 1f
                )
                val preparation = engine.prepare(plan) { message ->
                    if (isActive) {
                        _state.value = CommandUiState.Working(message)
                    }
                }
                ensureActive()
                when (preparation) {
                    is CommandPreparationOutcome.Failed -> {
                        _state.value = CommandUiState.Error(preparation.message)
                    }
                    is CommandPreparationOutcome.Ready -> {
                        val result = engine.execute(plan, preparation.preparation) { message ->
                            if (isActive) {
                                _state.value = CommandUiState.Working(message)
                            }
                        }
                        ensureActive()
                        if (result.albums.isNotEmpty()) {
                            showAlbumList(plan, result)
                        } else {
                            pendingAlbums = null
                            handleOutcome(plan, result)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.value = CommandUiState.Error(
                    "That album download failed (${error.javaClass.simpleName})."
                )
            }
        }
    }

    private fun showAlbumList(
        plan: CommandPlan,
        outcome: CommandOutcome
    ) {
        val artist = outcome.albums.firstOrNull()?.artist?.takeIf { it.isNotBlank() }
            ?: plan.params.artist?.trim().orEmpty()
        pendingAlbums = PendingAlbums(artist, outcome.albums)
        pending = null
        pendingChoice = null
        _state.value = CommandUiState.AlbumList(artist, outcome.albums)
    }

    private fun showChoices(
        plan: CommandPlan,
        historyId: Long,
        outcome: CommandOutcome
    ) {
        val context = PendingChoice(
            plan = plan,
            historyId = historyId,
            prompt = outcome.choicePrompt ?: "Which one did you mean?",
            choices = outcome.choices.take(3)
        )
        pendingChoice = context
        pending = null
        pendingAlbums = null
        _state.value = CommandUiState.Choose(context.prompt, context.choices)
    }

    fun undoLast() {
        val undo = lastUndo ?: return
        lastUndo = null
        viewModelScope.launch {
            try {
                undo()
                _events.tryEmit(
                    CommandUiEvent.ShowSnackbar("Undone.", null)
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _events.tryEmit(
                    CommandUiEvent.ShowSnackbar(
                        "Couldn't undo (${error.javaClass.simpleName}).",
                        null
                    )
                )
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch { runCatching { engine.clearHistory() } }
    }

    fun setVoiceEnabled(enabled: Boolean) {
        preferences.setCommandVoiceEnabled(enabled)
    }

    fun setAiEnabled(enabled: Boolean) {
        preferences.setCommandAiEnabled(enabled)
    }

    fun setConfirmDestructive(enabled: Boolean) {
        preferences.setCommandConfirmDestructive(enabled)
    }

    private fun handleOutcome(plan: CommandPlan, outcome: CommandOutcome) {
        lastUndo = outcome.undo
        val autoOpenPlaylist = outcome.openPlaylistId != null &&
            outcome.openPlaylistAutomatically
        if (autoOpenPlaylist) {
            _events.tryEmit(CommandUiEvent.OpenPlaylist(outcome.openPlaylistId!!))
        }
        if (outcome.libraryFilter != null) {
            _events.tryEmit(CommandUiEvent.OpenLibrary(outcome.libraryFilter))
        }
        val autoOpenSearch = outcome.openSearchQuery != null &&
            plan.intent == CommandIntent.SEARCH && outcome.libraryFilter == null
        if (autoOpenSearch) {
            _events.tryEmit(
                CommandUiEvent.OpenSearch(outcome.openSearchQuery!!, outcome.openSearchServiceId)
            )
        }
        val action: CommandSnackbarAction? = when {
            outcome.undo != null -> CommandSnackbarAction.Undo
            outcome.openPlaylistId != null && !autoOpenPlaylist ->
                CommandSnackbarAction.OpenPlaylist(outcome.openPlaylistId)
            outcome.openSearchQuery != null && !autoOpenSearch ->
                CommandSnackbarAction.OpenSearch(
                    outcome.openSearchQuery,
                    outcome.openSearchServiceId
                )
            outcome.libraryFilter != null ->
                CommandSnackbarAction.OpenLibrary(outcome.libraryFilter)
            else -> null
        }
        _events.tryEmit(CommandUiEvent.ShowSnackbar(outcome.message, action))
        _events.tryEmit(CommandUiEvent.DismissSheet)
        pending = null
        pendingAlbums = null
        _state.value = CommandUiState.Idle
    }
}
