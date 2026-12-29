package org.schabi.newpipe.music.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.schabi.newpipe.R
import org.schabi.newpipe.music.commands.CommandAlbum
import org.schabi.newpipe.music.commands.CommandHistoryItem
import org.schabi.newpipe.music.commands.CommandSource
import org.schabi.newpipe.music.commands.CommandTranscriptSource
import org.schabi.newpipe.music.commands.CommandVoiceRecognizer
import org.schabi.newpipe.music.ui.viewmodel.CommandUiState
import java.util.Locale

private val COMMAND_EXAMPLES = listOf(
    "show me albums from skepta",
    "download skepta's konnichiwa album",
    "create a playlist of Frank Ocean and start playing it",
    "add Drake's Time Flies to playlist Gym",
    "rename playlist Gym to Cardio",
    "edit title of this song to New Title",
    "delete playlist Cardio",
    "make a 30-minute gym mix, no slowed",
    "play drake time flies slowed",
    "bin this and download the flac"
)

/**
 * Bottom-sheet command console: text + Android speech, example chips, recent history and the
 * preview card for destructive/large actions. Parsing/preparation/execution live in
 * CommandViewModel so this composable only owns local text and speech UI state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommandSheet(
    state: CommandUiState,
    history: List<CommandHistoryItem>,
    voiceEnabled: Boolean,
    aiEnabled: Boolean,
    hasDeepSeekKey: Boolean,
    confirmDestructive: Boolean,
    onVoiceEnabledChange: (Boolean) -> Unit,
    onAiEnabledChange: (Boolean) -> Unit,
    onConfirmDestructiveChange: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onSubmit: (String, CommandTranscriptSource) -> Unit,
    onConfirm: () -> Unit,
    onChoose: (Int) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    deepseekTokensUsed: Long = 0L,
    deepseekMonthlyTokenCap: Long = 0L,
    onDownloadAlbums: (List<Int>) -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        CommandSheetContent(
            state = state,
            history = history,
            voiceEnabled = voiceEnabled,
            aiEnabled = aiEnabled,
            hasDeepSeekKey = hasDeepSeekKey,
            confirmDestructive = confirmDestructive,
            onVoiceEnabledChange = onVoiceEnabledChange,
            onAiEnabledChange = onAiEnabledChange,
            onConfirmDestructiveChange = onConfirmDestructiveChange,
            onClearHistory = onClearHistory,
            onSubmit = onSubmit,
            onConfirm = onConfirm,
            onChoose = onChoose,
            onCancel = onCancel,
            deepseekTokensUsed = deepseekTokensUsed,
            deepseekMonthlyTokenCap = deepseekMonthlyTokenCap,
            onDownloadAlbums = onDownloadAlbums
        )
    }
}

@Composable
private fun CommandSheetContent(
    state: CommandUiState,
    history: List<CommandHistoryItem>,
    voiceEnabled: Boolean,
    aiEnabled: Boolean,
    hasDeepSeekKey: Boolean,
    confirmDestructive: Boolean,
    onVoiceEnabledChange: (Boolean) -> Unit,
    onAiEnabledChange: (Boolean) -> Unit,
    onConfirmDestructiveChange: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onSubmit: (String, CommandTranscriptSource) -> Unit,
    onConfirm: () -> Unit,
    onChoose: (Int) -> Unit,
    onCancel: () -> Unit,
    deepseekTokensUsed: Long = 0L,
    deepseekMonthlyTokenCap: Long = 0L,
    onDownloadAlbums: (List<Int>) -> Unit = {}
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var input by remember { mutableStateOf("") }
    var transcriptSource by remember { mutableStateOf(CommandTranscriptSource.TEXT) }
    var listening by remember { mutableStateOf(false) }
    var localMessage by remember { mutableStateOf<String?>(null) }
    var pendingVoiceStart by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val voice = remember { CommandVoiceRecognizer(context) }
    val lowConfidenceText = stringResource(R.string.pm_command_voice_heard_low)
    val permissionNeededMessage = stringResource(R.string.pm_command_permission_needed)
    val voiceDisabledMessage = stringResource(R.string.pm_command_voice_toggle)
    val needInputMessage = stringResource(R.string.pm_command_need_input)

    DisposableEffect(Unit) {
        onDispose { voice.destroy() }
    }

    val beginListening: () -> Unit = {
        localMessage = null
        voice.start(
            onListening = { listening = it },
            onTranscript = { text, confidence ->
                listening = false
                input = text
                transcriptSource = CommandTranscriptSource.VOICE
                if (confidence < 0.6f) {
                    localMessage = String.format(lowConfidenceText, text)
                } else {
                    localMessage = null
                    onSubmit(text.trim(), CommandTranscriptSource.VOICE)
                }
            },
            onError = { message ->
                listening = false
                localMessage = message
            }
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingVoiceStart = true
        } else {
            localMessage = permissionNeededMessage
        }
    }
    LaunchedEffect(pendingVoiceStart) {
        if (pendingVoiceStart) {
            pendingVoiceStart = false
            beginListening()
        }
    }
    LaunchedEffect(voiceEnabled) {
        if (!voiceEnabled && listening) {
            voice.stop()
            listening = false
        }
    }
    val startVoice: () -> Unit = {
        if (!voiceEnabled) {
            localMessage = voiceDisabledMessage
        } else if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            beginListening()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val submitInput: () -> Unit = {
        if (listening) {
            voice.stop()
            listening = false
        }
        val text = input.trim()
        if (text.isEmpty()) {
            localMessage = needInputMessage
        } else {
            localMessage = null
            onSubmit(text, transcriptSource)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.pm_command_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { showSettings = !showSettings }) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.pm_command_settings),
                    tint = if (showSettings) colors.primary else colors.onSurfaceVariant
                )
            }
        }

        when (state) {
            is CommandUiState.Working -> {
                Spacer(Modifier.height(18.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurface
                    )
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.pm_command_cancel))
                }
            }

            is CommandUiState.Preview -> {
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = colors.surfaceContainerHigh,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = if (state.source == CommandSource.DEEPSEEK) {
                                stringResource(R.string.pm_command_ai_deepseek)
                            } else {
                                stringResource(R.string.pm_command_ai_local)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = state.previewText,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "\"${state.rawText}\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = onCancel) {
                                Text(stringResource(R.string.pm_command_cancel))
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = onConfirm) {
                                Text(stringResource(R.string.pm_command_confirm))
                            }
                        }
                    }
                }
            }

            is CommandUiState.AlbumList -> {
                AlbumPicker(
                    artist = state.artist,
                    albums = state.albums,
                    onCancel = onCancel,
                    onDownload = onDownloadAlbums
                )
            }

            is CommandUiState.Choose -> {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = state.prompt,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(8.dp))
                state.choices.forEachIndexed { index, choice ->
                    Surface(
                        color = colors.surfaceContainerHigh,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable { onChoose(index) }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = choice.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = choice.artist.ifBlank {
                                        stringResource(R.string.pm_unknown_artist)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (choice.durationMs > 0) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = formatChoiceDuration(choice.durationMs),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.pm_command_cancel))
                }
            }

            else -> {
                var errorMessage: String? = null
                if (state is CommandUiState.Error) {
                    errorMessage = state.message
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { value ->
                            input = value
                            transcriptSource = CommandTranscriptSource.TEXT
                            localMessage = null
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text(stringResource(R.string.pm_command_title)) },
                        placeholder = {
                            Text(stringResource(R.string.pm_command_hint))
                        },
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitInput() })
                    )
                    if (voiceEnabled) {
                        FilledTonalIconButton(
                            onClick = {
                                if (listening) {
                                    voice.stop()
                                    listening = false
                                } else {
                                    startVoice()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (listening) {
                                    Icons.Rounded.StopCircle
                                } else {
                                    Icons.Rounded.Mic
                                },
                                contentDescription = stringResource(
                                    if (listening) R.string.pm_command_voice_stop
                                    else R.string.pm_command_voice
                                )
                            )
                        }
                    }
                    IconButton(
                        onClick = submitInput,
                        enabled = input.isNotBlank() && state !is CommandUiState.Working
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Send,
                            contentDescription = stringResource(R.string.pm_command_send)
                        )
                    }
                }
                if (listening) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.pm_command_listening),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primary
                    )
                }
                localMessage?.let { message ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error
                    )
                }
                errorMessage?.let { message ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error
                    )
                }
                if (showSettings) {
                    Spacer(Modifier.height(14.dp))
                    CommandSettingsCard(
                        historyCount = history.size,
                        voiceEnabled = voiceEnabled,
                        aiEnabled = aiEnabled,
                        hasDeepSeekKey = hasDeepSeekKey,
                        confirmDestructive = confirmDestructive,
                        onVoiceEnabledChange = onVoiceEnabledChange,
                        onAiEnabledChange = onAiEnabledChange,
                        onConfirmDestructiveChange = onConfirmDestructiveChange,
                        onClearHistory = onClearHistory,
                        deepseekTokensUsed = deepseekTokensUsed,
                        deepseekMonthlyTokenCap = deepseekMonthlyTokenCap
                    )
                }
                if (history.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.pm_command_recent),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface
                    )
                    Spacer(Modifier.height(4.dp))
                    history.take(6).forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    input = item.rawText
                                    transcriptSource = item.transcriptSource
                                    localMessage = null
                                }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.rawText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (item.transcriptSource == CommandTranscriptSource.VOICE) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "voice",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.pm_command_examples),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(COMMAND_EXAMPLES) { example ->
                        AssistChip(
                            onClick = {
                                input = example
                                transcriptSource = CommandTranscriptSource.TEXT
                                localMessage = null
                            },
                            label = { Text(example) }
                        )
                    }
                }
            }
        }
    }
}

private fun formatChoiceDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

@Composable
private fun AlbumPicker(
    artist: String,
    albums: List<CommandAlbum>,
    onCancel: () -> Unit,
    onDownload: (List<Int>) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var selected by remember(albums) { mutableStateOf(setOf<Int>()) }
    Spacer(Modifier.height(12.dp))
    Text(
        text = stringResource(R.string.pm_command_albums_by, artist),
        style = MaterialTheme.typography.titleMedium,
        color = colors.onSurface
    )
    Spacer(Modifier.height(2.dp))
    Text(
        text = stringResource(R.string.pm_command_albums_hint),
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant
    )
    Spacer(Modifier.height(8.dp))
    albums.forEachIndexed { index, album ->
        val checked = index in selected
        val meta = albumMeta(album)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    selected = if (checked) selected - index else selected + index
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { value ->
                    selected = if (value) selected + index else selected - index
                }
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp)
            ) {
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onCancel) {
            Text(stringResource(R.string.pm_command_cancel))
        }
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = { onDownload(selected.sorted().toList()) },
            enabled = selected.isNotEmpty()
        ) {
            Text(stringResource(R.string.pm_command_download_selected, selected.size))
        }
    }
}

private fun albumMeta(album: CommandAlbum): String {
    val year = album.releaseDate
        ?.trim()
        ?.take(4)
        ?.takeIf { it.length == 4 && it.all(Char::isDigit) }
    val type = album.recordType
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { raw ->
            when (raw.lowercase(Locale.ROOT)) {
                "album" -> "Album"
                "ep" -> "EP"
                "single" -> "Single"
                "compile" -> "Album"
                else -> raw.replaceFirstChar { it.uppercase(Locale.ROOT) }
            }
        }
    return listOfNotNull(
        album.artist.takeIf { it.isNotBlank() },
        year,
        type,
        album.trackCount?.let { "$it tracks" }
    ).joinToString(" · ")
}

@Composable
private fun CommandSettingsCard(
    historyCount: Int,
    voiceEnabled: Boolean,
    aiEnabled: Boolean,
    hasDeepSeekKey: Boolean,
    confirmDestructive: Boolean,
    onVoiceEnabledChange: (Boolean) -> Unit,
    onAiEnabledChange: (Boolean) -> Unit,
    onConfirmDestructiveChange: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    deepseekTokensUsed: Long,
    deepseekMonthlyTokenCap: Long
) {
    val colors = MaterialTheme.colorScheme
    val remainingTokens = (deepseekMonthlyTokenCap - deepseekTokensUsed).coerceAtLeast(0L)
    val tokenNumbers = remember(remainingTokens) {
        java.text.NumberFormat.getIntegerInstance().format(remainingTokens)
    }
    Surface(
        color = colors.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.pm_command_settings),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            CommandSettingRow(
                title = stringResource(R.string.pm_command_voice_toggle),
                subtitle = stringResource(R.string.pm_command_voice_toggle_sub),
                checked = voiceEnabled,
                onCheckedChange = onVoiceEnabledChange
            )
            CommandSettingRow(
                title = stringResource(R.string.pm_command_ai_toggle),
                subtitle = if (hasDeepSeekKey) {
                    if (deepseekMonthlyTokenCap > 0L) {
                        stringResource(R.string.pm_command_ai_toggle_sub) + "\n" +
                            stringResource(
                                R.string.pm_deepseek_usage_remaining,
                                tokenNumbers
                            )
                    } else {
                        stringResource(R.string.pm_command_ai_toggle_sub)
                    }
                } else {
                    stringResource(R.string.pm_command_ai_no_key)
                },
                checked = aiEnabled,
                onCheckedChange = onAiEnabledChange
            )
            CommandSettingRow(
                title = stringResource(R.string.pm_command_confirm_toggle),
                subtitle = stringResource(R.string.pm_command_confirm_toggle_sub),
                checked = confirmDestructive,
                onCheckedChange = onConfirmDestructiveChange
            )
            TextButton(
                onClick = onClearHistory,
                enabled = historyCount > 0,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
            ) {
                Text(stringResource(R.string.pm_command_clear_history))
            }
        }
    }
}

@Composable
private fun CommandSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
