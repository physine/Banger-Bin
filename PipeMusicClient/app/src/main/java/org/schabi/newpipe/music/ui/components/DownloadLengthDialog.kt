package org.schabi.newpipe.music.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.download.DownloadLengthFilter
import org.schabi.newpipe.music.ui.formatDuration
import kotlin.math.roundToLong

/**
 * Asks for a maximum song length before a playlist batch is queued. The slider spans zero to the
 * longest song in the chosen songs; zero means no limit. The caller filters the batch with the
 * returned millisecond limit.
 */
@Composable
fun DownloadLengthDialog(
    durationsMs: List<Long>,
    onDismiss: () -> Unit,
    onConfirm: (maxDurationMs: Long) -> Unit
) {
    val longestMs = DownloadLengthFilter.longestDurationMs(durationsMs)
    val maxSeconds = (longestMs / 1000f).coerceAtLeast(1f)
    var sliderValue by remember { mutableFloatStateOf(0f) }
    val limitMs = if (sliderValue < 1f) 0L else (sliderValue * 1000f).roundToLong()
    val excluded = DownloadLengthFilter.excludedCount(durationsMs, limitMs)
    val included = durationsMs.size - excluded
    val limitLabel = if (limitMs <= 0L) {
        stringResource(R.string.pm_download_length_off)
    } else {
        formatDuration(limitMs)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pm_download_length_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.pm_download_length_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.pm_download_length_slider, limitLabel),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Slider(
                    value = sliderValue,
                    onValueChange = { sliderValue = it },
                    valueRange = 0f..maxSeconds,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = if (included == 0) {
                        stringResource(R.string.pm_download_length_none)
                    } else {
                        stringResource(
                            R.string.pm_download_length_summary,
                            included,
                            durationsMs.size
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (included == 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(limitMs) },
                enabled = included > 0
            ) {
                Text(stringResource(R.string.pm_action_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.pm_action_cancel))
            }
        }
    )
}
