package org.schabi.newpipe.music.ui.screens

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Button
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.ui.components.GlassCard
import java.text.NumberFormat

/**
 * Full-screen DeepSeek settings. The API key is write-only here: it is encrypted in the Android
 * keystore and only the has/save state is shown. Model, monthly token cap and the pending count
 * are live so the screen reflects worker progress without manual refresh.
 */
@Composable
fun MetadataEnrichmentScreen(
    enabled: Boolean,
    keyPresent: Boolean,
    model: String,
    monthlyTokenCap: Long,
    tokensUsed: Long,
    pendingCount: Int,
    lastError: String?,
    onEnabledChange: (Boolean) -> Unit,
    onSaveKey: (String) -> Boolean,
    onClearKey: () -> Unit,
    onModelChange: (String) -> Unit,
    onCapChange: (Long) -> Unit,
    onEnrichNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val numbers = remember { NumberFormat.getIntegerInstance() }
    var keyInput by remember { mutableStateOf("") }
    var keyMessage by remember { mutableStateOf<String?>(null) }
    var keyMessageIsError by remember { mutableStateOf(false) }
    var modelInput by remember(model) { mutableStateOf(model) }
    var capInput by remember(monthlyTokenCap) { mutableStateOf(monthlyTokenCap.toString()) }
    val capValue = capInput.toLongOrNull()
    val capInvalid = capValue == null || capValue <= 0L
    val keySavedMessage = stringResource(R.string.pm_deepseek_key_saved_message)
    val keyError = stringResource(R.string.pm_deepseek_key_error)
    val keyNeeded = stringResource(R.string.pm_deepseek_key_needed)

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
                        text = stringResource(R.string.pm_metadata_settings_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface
                    )
                    Text(
                        text = stringResource(R.string.pm_metadata_settings_sub),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.pm_deepseek_info),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(14.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.pm_deepseek_enabled),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface
                        )
                        Text(
                            text = stringResource(R.string.pm_deepseek_enabled_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = enabled, onCheckedChange = onEnabledChange)
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (keyPresent) {
                        stringResource(R.string.pm_deepseek_key_saved)
                    } else {
                        stringResource(R.string.pm_deepseek_key_missing)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (keyPresent) colors.primary else colors.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { value ->
                        keyInput = value
                        keyMessage = null
                    },
                    label = { Text(stringResource(R.string.pm_deepseek_api_key)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.pm_deepseek_key_encrypted),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (keyPresent) {
                        TextButton(onClick = {
                            onClearKey()
                            keyInput = ""
                            keyMessage = null
                        }) {
                            Text(stringResource(R.string.pm_deepseek_clear_key))
                        }
                    }
                    TextButton(
                        onClick = {
                            if (keyInput.isBlank()) {
                                keyMessage = keyNeeded
                                keyMessageIsError = true
                            } else {
                                val saved = onSaveKey(keyInput.trim())
                                keyMessage = if (saved) keySavedMessage else keyError
                                keyMessageIsError = !saved
                                if (saved) {
                                    keyInput = ""
                                }
                            }
                        },
                        enabled = keyInput.isNotBlank()
                    ) {
                        Text(stringResource(R.string.pm_deepseek_save_key))
                    }
                }
                keyMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (keyMessageIsError) colors.error else colors.primary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.pm_deepseek_section_limits),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = modelInput,
                    onValueChange = { value ->
                        modelInput = value
                        val clean = value.trim()
                        if (clean.isNotEmpty()) {
                            onModelChange(clean)
                        }
                    },
                    label = { Text(stringResource(R.string.pm_deepseek_model)) },
                    supportingText = {
                        Text(stringResource(R.string.pm_deepseek_model_hint))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = capInput,
                    onValueChange = { value ->
                        val digits = value.filter { it.isDigit() }
                        capInput = digits
                        val parsed = digits.toLongOrNull()
                        if (parsed != null && parsed > 0L) {
                            onCapChange(parsed)
                        }
                    },
                    label = { Text(stringResource(R.string.pm_deepseek_monthly_cap)) },
                    supportingText = {
                        Text(
                            if (capInvalid) {
                                stringResource(R.string.pm_deepseek_cap_invalid)
                            } else {
                                stringResource(R.string.pm_deepseek_cap_hint)
                            }
                        )
                    },
                    isError = capInvalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.pm_deepseek_usage,
                        numbers.format(tokensUsed),
                        numbers.format(monthlyTokenCap)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (pendingCount > 0) {
                        stringResource(R.string.pm_deepseek_pending, pendingCount)
                    } else {
                        stringResource(R.string.pm_deepseek_pending_zero)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface
                )
            }

            Spacer(Modifier.height(14.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onEnrichNow,
                    enabled = enabled && keyPresent && pendingCount > 0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.pm_deepseek_enrich_now))
                }
                if (!enabled || !keyPresent) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.pm_deepseek_ready_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                lastError?.let { error ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.pm_deepseek_error, error),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error
                    )
                }
            }
        }
    }
}
