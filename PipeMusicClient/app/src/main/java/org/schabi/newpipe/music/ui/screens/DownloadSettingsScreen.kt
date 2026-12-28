package org.schabi.newpipe.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.data.db.PlaylistWithCount
import org.schabi.newpipe.music.download.DownloadPathTemplate
import org.schabi.newpipe.music.download.DownloadRuleKeys
import org.schabi.newpipe.music.download.DownloadTemplateContext
import org.schabi.newpipe.music.download.TemplateError
import org.schabi.newpipe.music.ui.components.GlassCard

/**
 * Full-screen editor for audio/video download templates, the "ask where" toggle and per-playlist
 * and per-channel folder rules. Templates are validated before saving; the worker additionally
 * validates every rendered path, so a corrupted preference cannot write outside the chosen root.
 */
@Composable
fun DownloadSettingsScreen(
    audioTemplate: String,
    videoTemplate: String,
    askWhereToDownload: Boolean,
    rules: Map<String, String>,
    playlists: List<PlaylistWithCount>,
    onAudioTemplateChange: (String) -> Unit,
    onVideoTemplateChange: (String) -> Unit,
    onAskWhereChange: (Boolean) -> Unit,
    onRuleChange: (String, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var audioInput by remember(audioTemplate) { mutableStateOf(audioTemplate) }
    var videoInput by remember(videoTemplate) { mutableStateOf(videoTemplate) }
    var playlistRuleTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var channelDialogTarget by remember { mutableStateOf<ChannelRuleEdit?>(null) }
    val audioError = DownloadPathTemplate.validate(audioInput)
    val videoError = DownloadPathTemplate.validate(videoInput)
    val channelRules = remember(rules) {
        rules.filterKeys { it.startsWith(CHANNEL_PREFIX) }
            .toList()
            .sortedBy { it.first }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.pm_action_back),
                        tint = colors.onSurface
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.pm_download_settings_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface
                    )
                    Text(
                        text = stringResource(R.string.pm_download_settings_sub),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        onAudioTemplateChange(audioInput.trim())
                        onVideoTemplateChange(videoInput.trim())
                        onDismiss()
                    },
                    enabled = audioError == null && videoError == null
                ) {
                    Text(stringResource(R.string.pm_action_save))
                }
            }
            Spacer(Modifier.height(16.dp))

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                TemplateField(
                    label = stringResource(R.string.pm_download_audio_template),
                    value = audioInput,
                    error = audioError,
                    previewExtension = "opus",
                    onValueChange = { audioInput = it },
                    onReset = { audioInput = DownloadPathTemplate.DEFAULT_AUDIO }
                )
                Spacer(Modifier.height(14.dp))
                TemplateField(
                    label = stringResource(R.string.pm_download_video_template),
                    value = videoInput,
                    error = videoError,
                    previewExtension = "mp4",
                    onValueChange = { videoInput = it },
                    onReset = { videoInput = DownloadPathTemplate.DEFAULT_VIDEO }
                )
            }

            Spacer(Modifier.height(14.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.pm_download_ask_where),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface
                        )
                        Text(
                            text = stringResource(R.string.pm_download_ask_where_sub),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = askWhereToDownload,
                        onCheckedChange = onAskWhereChange
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.pm_download_rules_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface
                )
                Text(
                    text = stringResource(R.string.pm_download_rules_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                playlists.forEach { playlist ->
                    val key = DownloadRuleKeys.playlist(playlist.id)
                    val rule = rules[key]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { playlistRuleTarget = playlist }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = playlist.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = rule ?: stringResource(R.string.pm_download_rule_default),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (rule == null) {
                                    colors.onSurfaceVariant
                                } else {
                                    colors.primary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.pm_download_rule_channel_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        channelDialogTarget = ChannelRuleEdit(
                            originalKey = null,
                            name = "",
                            template = ""
                        )
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.pm_download_add_channel_rule))
                    }
                }
                if (channelRules.isEmpty()) {
                    Text(
                        text = stringResource(R.string.pm_download_rules_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                } else {
                    channelRules.forEach { (key, template) ->
                        val channelName = key.removePrefix(CHANNEL_PREFIX)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    channelDialogTarget = ChannelRuleEdit(
                                        originalKey = key,
                                        name = channelName,
                                        template = template
                                    )
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channelName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = template,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onRuleChange(key, null) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = stringResource(R.string.pm_action_delete),
                                    tint = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    playlistRuleTarget?.let { playlist ->
        val key = DownloadRuleKeys.playlist(playlist.id)
        FolderRuleTemplateDialog(
            title = stringResource(R.string.pm_download_rule_playlist, playlist.name),
            description = stringResource(R.string.pm_playlist_download_rule_sub),
            initialTemplate = rules[key].orEmpty(),
            onDismiss = { playlistRuleTarget = null },
            onSave = { template ->
                onRuleChange(key, template.ifBlank { null })
                playlistRuleTarget = null
            },
            onClear = if (rules[key].isNullOrBlank()) {
                null
            } else {
                { onRuleChange(key, null) }
            }
        )
    }

    channelDialogTarget?.let { edit ->
        ChannelRuleDialog(
            edit = edit,
            onDismiss = { channelDialogTarget = null },
            onSave = { name, template ->
                val newKey = DownloadRuleKeys.channel(name)
                if (edit.originalKey != null && edit.originalKey != newKey) {
                    onRuleChange(edit.originalKey, null)
                }
                onRuleChange(newKey, template.ifBlank { null })
                channelDialogTarget = null
            },
            onDelete = edit.originalKey?.let { originalKey ->
                {
                    onRuleChange(originalKey, null)
                    channelDialogTarget = null
                }
            }
        )
    }
}

private const val CHANNEL_PREFIX = "channel:"

private data class ChannelRuleEdit(
    val originalKey: String?,
    val name: String,
    val template: String
)

@Composable
private fun TemplateField(
    label: String,
    value: String,
    error: TemplateError?,
    previewExtension: String,
    onValueChange: (String) -> Unit,
    onReset: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        shape = RoundedCornerShape(16.dp),
        supportingText = {
            Text(
                text = templateErrorText(error) ?: stringResource(R.string.pm_download_template_hint),
                color = if (error != null) colors.error else colors.onSurfaceVariant
            )
        }
    )
    if (error == null) {
        Text(
            text = stringResource(
                R.string.pm_download_template_preview,
                previewPath(value, previewExtension)
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.primary,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
    TextButton(onClick = onReset, modifier = Modifier.padding(top = 2.dp)) {
        Text(stringResource(R.string.pm_source_priority_reset))
    }
}

@Composable
fun FolderRuleTemplateDialog(
    title: String,
    description: String,
    initialTemplate: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onClear: (() -> Unit)?
) {
    var input by remember(initialTemplate) { mutableStateOf(initialTemplate) }
    val error = if (input.isBlank()) null else DownloadPathTemplate.validate(input)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.pm_download_rule_template)) },
                    singleLine = true,
                    isError = error != null,
                    shape = RoundedCornerShape(16.dp),
                    supportingText = {
                        Text(
                            text = templateErrorText(error)
                                ?: stringResource(R.string.pm_download_template_hint)
                        )
                    }
                )
                if (error == null) {
                    Text(
                        text = stringResource(
                            R.string.pm_download_template_preview,
                            previewPath(input, "opus")
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(input.trim()) },
                enabled = error == null
            ) {
                Text(stringResource(R.string.pm_action_save))
            }
        },
        dismissButton = {
            Row {
                if (onClear != null) {
                    TextButton(onClick = onClear) {
                        Text(
                            text = stringResource(R.string.pm_action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.pm_action_cancel))
                }
            }
        }
    )
}

@Composable
private fun ChannelRuleDialog(
    edit: ChannelRuleEdit,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onDelete: (() -> Unit)?
) {
    var name by remember(edit) { mutableStateOf(edit.name) }
    var template by remember(edit) { mutableStateOf(edit.template) }
    val nameMissing = name.isBlank()
    val templateError = if (template.isBlank()) {
        if (edit.originalKey == null) TemplateError.EMPTY else null
    } else {
        DownloadPathTemplate.validate(template)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (edit.originalKey == null) {
                    stringResource(R.string.pm_download_add_channel_rule)
                } else {
                    stringResource(R.string.pm_download_rule_channel, edit.name)
                }
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.pm_download_rule_channel_name)) },
                    singleLine = true,
                    isError = nameMissing,
                    shape = RoundedCornerShape(16.dp),
                    supportingText = {
                        if (nameMissing) {
                            Text(stringResource(R.string.pm_download_channel_required))
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = template,
                    onValueChange = { template = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.pm_download_rule_template)) },
                    singleLine = true,
                    isError = templateError != null,
                    shape = RoundedCornerShape(16.dp),
                    supportingText = {
                        Text(
                            text = templateErrorText(templateError)
                                ?: stringResource(R.string.pm_download_template_hint)
                        )
                    }
                )
                if (template.isNotBlank() && templateError == null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(
                            R.string.pm_download_template_preview,
                            previewPath(template, "opus")
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim(), template.trim()) },
                enabled = !nameMissing && templateError == null
            ) {
                Text(stringResource(R.string.pm_action_save))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(
                            text = stringResource(R.string.pm_action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.pm_action_cancel))
                }
            }
        }
    )
}

@Composable
private fun templateErrorText(error: TemplateError?): String? = when (error) {
    null -> null
    TemplateError.EMPTY -> stringResource(R.string.pm_download_template_invalid_empty)
    TemplateError.NO_PLACEHOLDER ->
        stringResource(R.string.pm_download_template_invalid_no_placeholder)
    TemplateError.UNKNOWN_PLACEHOLDER ->
        stringResource(R.string.pm_download_template_invalid_unknown)
    TemplateError.UNSAFE_SEGMENT ->
        stringResource(R.string.pm_download_template_invalid_unsafe)
}

private fun previewPath(template: String, extension: String): String =
    DownloadPathTemplate.render(
        template,
        DownloadTemplateContext(
            source = "YouTube",
            artist = "Artist",
            album = "Album",
            title = "Title",
            playlist = "Playlist",
            channel = "Channel"
        )
    ).relativePath(extension)
