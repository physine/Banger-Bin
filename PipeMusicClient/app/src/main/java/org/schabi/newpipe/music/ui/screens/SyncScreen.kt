package org.schabi.newpipe.music.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.schabi.newpipe.R
import org.schabi.newpipe.music.sync.ConnectResult
import org.schabi.newpipe.music.sync.GitHubSyncManager
import org.schabi.newpipe.music.sync.GitHubSyncState
import org.schabi.newpipe.music.sync.SyncErrorKind
import org.schabi.newpipe.music.ui.components.GlassCard
import org.schabi.newpipe.music.ui.viewmodel.GitHubSyncViewModel

/** Full screen page of the GitHub sync settings, opened from the profile tab. */
@Composable
fun GitHubSyncScreen(onDismiss: () -> Unit) {
    val viewModel: GitHubSyncViewModel = viewModel()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    // The "connected" message belongs to this visit of the page only.
    DisposableEffect(viewModel) { onDispose { viewModel.clearConnectMessage() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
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
                Column {
                    Text(
                        text = stringResource(R.string.pm_sync_github),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface
                    )
                    Text(
                        text = stringResource(R.string.pm_sync_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            if (sync.configured) {
                GitHubSyncStatus(
                    state = sync,
                    onSyncNow = viewModel::syncNow,
                    onAutoSyncChange = viewModel::setAutoSync,
                    onDisconnect = viewModel::disconnect
                )
            } else {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    GitHubConnectForm(viewModel = viewModel)
                }
            }

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.pm_sync_what_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.pm_sync_what_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.pm_sync_token_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Token + repository form. Shared by the sync page and the first-launch guide; the guide shows
 * the connected state itself once [GitHubSyncState.configured] turns true.
 */
@Composable
fun GitHubConnectForm(viewModel: GitHubSyncViewModel = viewModel()) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val connect by viewModel.connect.collectAsStateWithLifecycle()
    // The token is deliberately not saved in the instance state.
    var token by remember { mutableStateOf("") }
    var repo by rememberSaveable { mutableStateOf(GitHubSyncViewModel.DEFAULT_REPO) }
    var showToken by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.pm_sync_step_token),
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface
        )
        OutlinedTextField(
            value = token,
            onValueChange = {
                token = it.trim()
                viewModel.clearConnectMessage()
            },
            label = { Text(stringResource(R.string.pm_sync_token_label)) },
            placeholder = { Text("ghp_… / github_pat_…") },
            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = { showToken = !showToken }) {
                    Icon(
                        imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = stringResource(
                            if (showToken) R.string.pm_sync_hide_token else R.string.pm_sync_show_token
                        )
                    )
                }
            },
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next
            ),
            singleLine = true,
            enabled = !connect.connecting,
            isError = connect.tokenMissing || connect.error == SyncErrorKind.TOKEN_INVALID,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(R.string.pm_sync_token_hint),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
        TextButton(onClick = { openUrl(context, GitHubSyncManager.TOKEN_URL) }) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.pm_sync_create_token))
        }

        Text(
            text = stringResource(R.string.pm_sync_step_repo),
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface
        )
        OutlinedTextField(
            value = repo,
            onValueChange = {
                repo = it
                viewModel.clearConnectMessage()
            },
            label = { Text(stringResource(R.string.pm_sync_repo_label)) },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done
            ),
            singleLine = true,
            enabled = !connect.connecting,
            isError = connect.error == SyncErrorKind.INVALID_REPO_NAME ||
                connect.error == SyncErrorKind.REPO_NOT_FOUND,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(R.string.pm_sync_repo_hint),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )

        val error = connect.error
        if (connect.tokenMissing || error != null) {
            Text(
                text = if (connect.tokenMissing) {
                    stringResource(R.string.pm_sync_error_token_empty)
                } else {
                    syncErrorText(error!!)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.error
            )
        }

        Button(
            onClick = { viewModel.connect(token, repo) },
            enabled = !connect.connecting,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (connect.connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.onPrimary
                )
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.pm_sync_connecting))
            } else {
                Text(stringResource(R.string.pm_sync_connect))
            }
        }
    }
}

/** Account, repository, last result and the actions of a configured sync. */
@Composable
fun GitHubSyncStatus(
    state: GitHubSyncState,
    onSyncNow: () -> Unit,
    onAutoSyncChange: (Boolean) -> Unit,
    onDisconnect: () -> Unit,
    showActions: Boolean = true
) {
    val config = state.config ?: return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var confirmDisconnect by remember { mutableStateOf(false) }
    val connectResult = connectResultMessage()

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        if (connectResult != null) {
            Text(
                text = connectResult,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.primary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        StatusLine(Icons.Rounded.Person, stringResource(R.string.pm_sync_account), config.login)
        StatusLine(
            icon = if (config.isPrivate) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
            label = stringResource(R.string.pm_sync_repository),
            value = config.fullName + " · " + stringResource(
                if (config.isPrivate) R.string.pm_sync_private else R.string.pm_sync_public
            )
        )
        if (!config.isPrivate) {
            Text(
                text = stringResource(R.string.pm_sync_public_warning),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.padding(start = 34.dp, bottom = 4.dp)
            )
        }
        StatusLine(Icons.Rounded.CloudSync, stringResource(R.string.pm_sync_status), syncStatusText(state))
        val report = state.lastReport
        if (report != null && state.lastError == null) {
            Text(
                text = stringResource(
                    R.string.pm_sync_report,
                    report.playlistCount,
                    report.trackCount,
                    report.favoriteCount
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 34.dp)
            )
        }

        if (showActions) {
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onSyncNow,
                enabled = !state.running,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (state.running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.onPrimary
                    )
                } else {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(stringResource(if (state.running) R.string.pm_sync_syncing else R.string.pm_sync_now))
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onAutoSyncChange(!config.autoSync) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.pm_sync_auto),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface
                    )
                    Text(
                        text = stringResource(R.string.pm_sync_auto_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(checked = config.autoSync, onCheckedChange = onAutoSyncChange)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { openUrl(context, "https://github.com/${config.fullName}") },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.pm_sync_open_repo))
                }
                OutlinedButton(
                    onClick = { confirmDisconnect = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.pm_sync_disconnect), color = colors.error)
                }
            }
        }
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(stringResource(R.string.pm_sync_disconnect_title)) },
            text = { Text(stringResource(R.string.pm_sync_disconnect_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    onDisconnect()
                }) {
                    Text(stringResource(R.string.pm_sync_disconnect), color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) {
                    Text(stringResource(R.string.pm_action_cancel))
                }
            }
        )
    }
}

/** Message about the connection that was just made, shown once above the status. */
@Composable
private fun connectResultMessage(): String? {
    val viewModel: GitHubSyncViewModel = viewModel()
    val connect by viewModel.connect.collectAsStateWithLifecycle()
    val result: ConnectResult.Connected = connect.result ?: return null
    val syncError = result.syncError
    return when {
        syncError != null -> stringResource(
            R.string.pm_sync_connected_sync_failed,
            result.repo,
            syncErrorText(syncError)
        )
        result.created -> stringResource(R.string.pm_sync_connected_created, result.repo)
        else -> stringResource(R.string.pm_sync_connected_existing, result.repo)
    }
}

@Composable
private fun StatusLine(icon: ImageVector, label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text(text = value, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        }
    }
}

@Composable
fun syncStatusText(state: GitHubSyncState): String {
    val error = state.lastError
    return when {
        state.config == null -> stringResource(R.string.pm_sync_status_off)
        state.running -> stringResource(R.string.pm_sync_syncing)
        error != null -> stringResource(R.string.pm_sync_failed, syncErrorText(error))
        state.lastSyncAt > 0 -> {
            val now = System.currentTimeMillis()
            val whenText = if (now - state.lastSyncAt < DateUtils.MINUTE_IN_MILLIS) {
                stringResource(R.string.pm_sync_just_now)
            } else {
                DateUtils.getRelativeTimeSpanString(
                    state.lastSyncAt,
                    now,
                    DateUtils.MINUTE_IN_MILLIS
                ).toString()
            }
            stringResource(R.string.pm_sync_last, whenText)
        }
        else -> stringResource(R.string.pm_sync_never)
    }
}

@Composable
fun syncErrorText(error: SyncErrorKind): String = stringResource(
    when (error) {
        SyncErrorKind.TOKEN_INVALID -> R.string.pm_sync_error_token
        SyncErrorKind.NO_PERMISSION -> R.string.pm_sync_error_permission
        SyncErrorKind.REPO_NOT_FOUND -> R.string.pm_sync_error_repo_not_found
        SyncErrorKind.INVALID_REPO_NAME -> R.string.pm_sync_error_repo_name
        SyncErrorKind.RATE_LIMITED -> R.string.pm_sync_error_rate_limited
        SyncErrorKind.NETWORK -> R.string.pm_sync_error_network
        SyncErrorKind.SERVER -> R.string.pm_sync_error_server
        SyncErrorKind.CONFLICT -> R.string.pm_sync_error_conflict
        SyncErrorKind.UNSUPPORTED_FORMAT -> R.string.pm_sync_error_format
        SyncErrorKind.INVALID_DATA -> R.string.pm_sync_error_data
        SyncErrorKind.KEYSTORE -> R.string.pm_sync_error_keystore
        SyncErrorKind.UNKNOWN -> R.string.pm_sync_error_unknown
    }
)

private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
    }
}
