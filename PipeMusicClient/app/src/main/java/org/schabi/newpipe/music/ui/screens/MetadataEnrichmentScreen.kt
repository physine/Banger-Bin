package org.schabi.newpipe.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.enrichment.DeepSeekKeyCheckResult
import org.schabi.newpipe.music.enrichment.DeepSeekKeyProblem
import org.schabi.newpipe.music.enrichment.DeepSeekModelCatalog
import org.schabi.newpipe.music.enrichment.DeepSeekModelInfo
import org.schabi.newpipe.music.ui.components.GlassCard
import java.text.NumberFormat

private sealed interface KeyCheckUi {
    data object Idle : KeyCheckUi
    data object Checking : KeyCheckUi
    data object Accepted : KeyCheckUi
    data object Rejected : KeyCheckUi
    data class Unverified(val problem: DeepSeekKeyProblem) : KeyCheckUi
}

/**
 * Full-screen DeepSeek settings. The API key is write-only here: it is encrypted in the Android
 * keystore and only the presence/verification state is shown. Saving a key triggers a free
 * GET /models check, which both confirms the key and populates the model dropdown. Audio is never
 * sent.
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
    onCheckKey: suspend () -> DeepSeekKeyCheckResult,
    onKeyVerified: () -> Unit,
    onClearKey: () -> Unit,
    onModelChange: (String) -> Unit,
    onCapChange: (Long) -> Unit,
    onEnrichNow: () -> Unit,
    lastfmKeyPresent: Boolean,
    onSaveLastfmKey: (String) -> Boolean,
    onClearLastfmKey: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val numbers = remember { NumberFormat.getIntegerInstance() }
    var keyInput by remember { mutableStateOf("") }
    var lastfmInput by remember { mutableStateOf("") }
    var lastfmMessage by remember { mutableStateOf<String?>(null) }
    var keyMessage by remember { mutableStateOf<String?>(null) }
    var keyCheck by remember { mutableStateOf<KeyCheckUi>(KeyCheckUi.Idle) }
    var availableModels by remember { mutableStateOf<List<DeepSeekModelInfo>>(emptyList()) }
    var checkRequest by remember { mutableIntStateOf(0) }
    var modelMenuExpanded by remember { mutableStateOf(false) }
    var capInput by remember(monthlyTokenCap) { mutableStateOf(monthlyTokenCap.toString()) }
    val modelOptions = remember(model, availableModels) {
        DeepSeekModelCatalog.merge(model, availableModels)
    }
    val capValue = capInput.toLongOrNull()
    val capInvalid = capValue == null || capValue <= 0L
    val remainingTokens = (monthlyTokenCap - tokensUsed).coerceAtLeast(0L)
    val keyError = stringResource(R.string.pm_deepseek_key_error)
    val keyNeeded = stringResource(R.string.pm_deepseek_key_needed)
    val checkingText = stringResource(R.string.pm_deepseek_key_checking)
    val acceptedText = stringResource(R.string.pm_deepseek_key_accepted)
    val rejectedText = stringResource(R.string.pm_deepseek_key_rejected)
    val networkText = stringResource(R.string.pm_deepseek_key_unverified_network)
    val serverText = stringResource(R.string.pm_deepseek_key_unverified_server)
    val unknownText = stringResource(R.string.pm_deepseek_key_unverified_unknown)
    val lastfmNeededText = stringResource(R.string.pm_discover_lastfm_needed)
    val lastfmSaveErrorText = stringResource(R.string.pm_discover_lastfm_save_error)

    LaunchedEffect(keyPresent, checkRequest) {
        if (!keyPresent) {
            if (keyCheck !is KeyCheckUi.Rejected) {
                keyCheck = KeyCheckUi.Idle
            }
            return@LaunchedEffect
        }
        keyCheck = KeyCheckUi.Checking
        when (val result = onCheckKey()) {
            is DeepSeekKeyCheckResult.Valid -> {
                availableModels = result.models
                keyCheck = KeyCheckUi.Accepted
                onKeyVerified()
            }
            DeepSeekKeyCheckResult.Invalid -> {
                keyCheck = KeyCheckUi.Rejected
                availableModels = emptyList()
                onClearKey()
            }
            is DeepSeekKeyCheckResult.Unverified -> {
                keyCheck = KeyCheckUi.Unverified(result.problem)
                onKeyVerified()
            }
        }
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
                            keyCheck = KeyCheckUi.Idle
                            availableModels = emptyList()
                            modelMenuExpanded = false
                        }) {
                            Text(stringResource(R.string.pm_deepseek_clear_key))
                        }
                    }
                    TextButton(
                        onClick = {
                            if (keyInput.isBlank()) {
                                keyMessage = keyNeeded
                            } else {
                                val saved = onSaveKey(keyInput.trim())
                                if (saved) {
                                    keyInput = ""
                                    keyMessage = null
                                    availableModels = emptyList()
                                    modelMenuExpanded = false
                                    checkRequest++
                                } else {
                                    keyMessage = keyError
                                }
                            }
                        },
                        enabled = keyInput.isNotBlank() && keyCheck !is KeyCheckUi.Checking
                    ) {
                        Text(stringResource(R.string.pm_deepseek_save_key))
                    }
                }
                keyMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error
                    )
                }
                when (val check = keyCheck) {
                    KeyCheckUi.Checking -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = checkingText,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    KeyCheckUi.Accepted -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = acceptedText,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primary
                            )
                        }
                    }
                    KeyCheckUi.Rejected -> {
                        Text(
                            text = rejectedText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error
                        )
                    }
                    is KeyCheckUi.Unverified -> {
                        val text = when (check.problem) {
                            DeepSeekKeyProblem.NETWORK -> networkText
                            DeepSeekKeyProblem.SERVER -> serverText
                            DeepSeekKeyProblem.UNEXPECTED -> unknownText
                        }
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error
                        )
                    }
                    KeyCheckUi.Idle -> Unit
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
                Text(
                    text = stringResource(R.string.pm_deepseek_model),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { modelMenuExpanded = true },
                        enabled = keyCheck !is KeyCheckUi.Checking,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(4.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = colors.onSurface
                        )
                    ) {
                        Text(
                            text = modelOptions.firstOrNull { it.id == model }?.label ?: model,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Start,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = modelMenuExpanded,
                        onDismissRequest = { modelMenuExpanded = false },
                        modifier = Modifier.widthIn(min = 260.dp)
                    ) {
                        modelOptions.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = option.label,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = {
                                    modelMenuExpanded = false
                                    onModelChange(option.id)
                                },
                                trailingIcon = if (option.id == model) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.primary
                                        )
                                    }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.pm_deepseek_model_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Spacer(Modifier.height(10.dp))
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
                Text(
                    text = stringResource(
                        R.string.pm_deepseek_usage_remaining,
                        numbers.format(remainingTokens)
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

            Spacer(Modifier.height(14.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.pm_discover_lastfm_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.pm_discover_lastfm_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (lastfmKeyPresent) {
                        stringResource(R.string.pm_discover_lastfm_key_saved)
                    } else {
                        stringResource(R.string.pm_discover_lastfm_key_missing)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (lastfmKeyPresent) colors.primary else colors.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = lastfmInput,
                    onValueChange = { value ->
                        lastfmInput = value
                        lastfmMessage = null
                    },
                    label = { Text(stringResource(R.string.pm_discover_lastfm_api_key)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.pm_discover_lastfm_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (lastfmKeyPresent) {
                        TextButton(onClick = {
                            onClearLastfmKey()
                            lastfmInput = ""
                            lastfmMessage = null
                        }) {
                            Text(stringResource(R.string.pm_discover_lastfm_clear))
                        }
                    }
                    TextButton(
                        onClick = {
                            if (lastfmInput.isBlank()) {
                                lastfmMessage = lastfmNeededText
                            } else {
                                val saved = onSaveLastfmKey(lastfmInput.trim())
                                if (saved) {
                                    lastfmInput = ""
                                    lastfmMessage = null
                                } else {
                                    lastfmMessage = lastfmSaveErrorText
                                }
                            }
                        },
                        enabled = lastfmInput.isNotBlank()
                    ) {
                        Text(stringResource(R.string.pm_discover_lastfm_save))
                    }
                }
                lastfmMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error
                    )
                }
            }
        }
    }
}
