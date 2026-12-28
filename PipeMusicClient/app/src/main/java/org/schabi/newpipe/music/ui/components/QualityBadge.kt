package org.schabi.newpipe.music.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.quality.AudioQuality
import org.schabi.newpipe.music.quality.PlaybackSource

fun sourceLabelRes(source: PlaybackSource): Int = when (source) {
    PlaybackSource.LOCAL -> R.string.pm_source_local
    PlaybackSource.BANDCAMP -> R.string.pm_source_bandcamp
    PlaybackSource.SOUNDCLOUD -> R.string.pm_source_soundcloud
    PlaybackSource.DEEZER -> R.string.pm_source_deezer
    PlaybackSource.YOUTUBE -> R.string.pm_source_youtube
    PlaybackSource.BILIBILI -> R.string.pm_source_bilibili
    PlaybackSource.NICONICO -> R.string.pm_source_niconico
    PlaybackSource.PEERTUBE -> R.string.pm_source_peertube
    PlaybackSource.MEDIA_CCC -> R.string.pm_source_media_ccc
    PlaybackSource.OTHER -> R.string.pm_source_other
}

@Composable
fun audioSourceLabel(source: PlaybackSource): String =
    stringResource(sourceLabelRes(source))

/**
 * Visible provenance of the selected audio, e.g. "YouTube · Opus · 160 kbps" or
 * "Local · FLAC · Lossless". The source is a platform label, never a logo.
 */
@Composable
fun QualityBadge(
    quality: AudioQuality?,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    if (quality == null) {
        return
    }
    val colors = MaterialTheme.colorScheme
    val source = audioSourceLabel(quality.source)
    val detail = when {
        quality.isLossless -> stringResource(R.string.pm_quality_lossless)
        quality.bitrateKbps != null ->
            stringResource(R.string.pm_quality_kbps, quality.bitrateKbps)
        else -> null
    }
    val fullText = listOfNotNull(source, quality.codec?.displayName, detail).joinToString(" · ")
    // The persistent mini-player has very little horizontal room, so its compact badge keeps the
    // codec and bitrate/lossless detail and exposes the full source text to accessibility.
    val text = if (compact) {
        listOfNotNull(quality.codec?.displayName, detail).ifEmpty { listOf(source) }
            .joinToString(" · ")
    } else {
        fullText
    }
    Surface(
        modifier = modifier.semantics { contentDescription = fullText },
        shape = CircleShape,
        color = colors.surfaceContainerHigh.copy(alpha = if (compact) 0.62f else 0.82f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 7.dp else 10.dp,
                vertical = if (compact) 2.dp else 5.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 4.dp else 5.dp)
                    .clip(CircleShape)
                    .background(colors.primary)
            )
            Spacer(Modifier.width(if (compact) 4.dp else 6.dp))
            Text(
                text = text,
                style = if (compact) {
                    MaterialTheme.typography.labelSmall
                } else {
                    MaterialTheme.typography.labelMedium
                },
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
