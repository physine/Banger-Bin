package org.schabi.newpipe.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.discovery.DiscoveryEntry
import org.schabi.newpipe.music.discovery.DiscoveryFeed
import org.schabi.newpipe.music.discovery.DiscoveryMix
import org.schabi.newpipe.music.discovery.DiscoveryOwnership
import org.schabi.newpipe.music.discovery.DiscoverySource

/**
 * The Home "Discover" block: Daily Mixes, Because You Played and Fresh for You. It deliberately
 * lives inside the existing Home LazyColumn instead of being a separate tab or page.
 */
@Composable
fun DiscoverySection(
    feed: DiscoveryFeed,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onPlayEntry: (DiscoveryEntry) -> Unit,
    onPlayMix: (DiscoveryMix) -> Unit,
    onBinEntry: (DiscoveryEntry) -> Unit,
    onAddToPlaylist: (DiscoveryEntry) -> Unit,
    onUpgradeEntry: (DiscoveryEntry) -> Unit,
    onSkipEntry: (DiscoveryEntry) -> Unit,
    onHideArtist: (DiscoveryEntry) -> Unit,
    onOpenSource: (DiscoveryEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.pm_discover_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (refreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.pm_discover_refresh),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (feed.fromCache && !refreshing) {
            Text(
                text = stringResource(R.string.pm_discover_offline),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.pm_discover_daily_mixes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (feed.dailyMixes.isEmpty()) {
                EmptyHint(stringResource(R.string.pm_discover_empty_daily))
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(feed.dailyMixes, key = { it.id }) { mix ->
                        DiscoveryMixCard(mix = mix, onPlay = { onPlayMix(mix) })
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = feed.becauseTitle
                    ?: stringResource(R.string.pm_discover_because_fallback),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (feed.because.isEmpty()) {
                EmptyHint(stringResource(R.string.pm_discover_empty_because))
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(feed.because, key = { it.id }) { entry ->
                        DiscoveryEntryCard(
                            entry = entry,
                            cardWidth = 148.dp,
                            compact = true,
                            onPlay = { onPlayEntry(entry) },
                            onBin = { onBinEntry(entry) },
                            onAddToPlaylist = { onAddToPlaylist(entry) },
                            onUpgrade = { onUpgradeEntry(entry) },
                            onSkip = { onSkipEntry(entry) },
                            onHideArtist = { onHideArtist(entry) },
                            onOpenSource = { onOpenSource(entry) }
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.pm_discover_fresh),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (feed.fresh.isEmpty()) {
                EmptyHint(
                    stringResource(
                        if (refreshing) {
                            R.string.pm_discover_empty_fresh_loading
                        } else {
                            R.string.pm_discover_empty_fresh
                        }
                    )
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(feed.fresh, key = { it.id }) { entry ->
                        DiscoveryEntryCard(
                            entry = entry,
                            cardWidth = 196.dp,
                            compact = false,
                            onPlay = { onPlayEntry(entry) },
                            onBin = { onBinEntry(entry) },
                            onAddToPlaylist = { onAddToPlaylist(entry) },
                            onUpgrade = { onUpgradeEntry(entry) },
                            onSkip = { onSkipEntry(entry) },
                            onHideArtist = { onHideArtist(entry) },
                            onOpenSource = { onOpenSource(entry) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

@Composable
private fun DiscoveryMixCard(mix: DiscoveryMix, onPlay: () -> Unit) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onPlay)
    ) {
        Box {
            Artwork(
                source = mix.artworkUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
                shape = RoundedCornerShape(4.dp),
                size = 250.dp
            )
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = mix.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = mix.subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DiscoveryEntryCard(
    entry: DiscoveryEntry,
    cardWidth: Dp,
    compact: Boolean,
    onPlay: () -> Unit,
    onBin: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onUpgrade: () -> Unit,
    onSkip: () -> Unit,
    onHideArtist: () -> Unit,
    onOpenSource: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember(entry.id) { mutableStateOf(false) }
    val openUrl = entry.resolvedSong?.url ?: entry.queryOrUrl
    val canOpenSource = openUrl.startsWith("http://") || openUrl.startsWith("https://")
    val ownershipBadge = when (entry.ownership) {
        DiscoveryOwnership.OWNED -> stringResource(R.string.pm_discover_in_bin)
        DiscoveryOwnership.VARIANT -> stringResource(R.string.pm_discover_variant)
        DiscoveryOwnership.UNIQUE -> null
    }

    Column(
        modifier = Modifier
            .width(cardWidth)
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onPlay)
    ) {
        Box {
            Artwork(
                source = entry.artworkUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardWidth),
                shape = RoundedCornerShape(4.dp),
                size = 280.dp
            )
            if (ownershipBadge != null) {
                Surface(
                    color = if (entry.ownership == DiscoveryOwnership.OWNED) {
                        colors.primary
                    } else {
                        colors.tertiary
                    },
                    contentColor = if (entry.ownership == DiscoveryOwnership.OWNED) {
                        colors.onPrimary
                    } else {
                        colors.onTertiary
                    },
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Text(
                        text = ownershipBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (compact) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                ) {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier
                            .size(32.dp)
                            .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.pm_discover_more),
                            tint = Color.White
                        )
                    }
                    DiscoveryMenu(
                        expanded = menuOpen,
                        entry = entry,
                        canOpenSource = canOpenSource,
                        onDismiss = { menuOpen = false },
                        onBin = onBin,
                        onAddToPlaylist = onAddToPlaylist,
                        onUpgrade = onUpgrade,
                        onSkip = onSkip,
                        onHideArtist = onHideArtist,
                        onOpenSource = onOpenSource
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = entry.title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = entry.artist.ifBlank { stringResource(R.string.pm_unknown_artist) },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!compact) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SourceBadge(entry.source)
                ReasonChip(entry.reasonLabel, Modifier.weight(1f))
            }
        } else {
            Text(
                text = entry.reasonLabel,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (!compact) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (entry.ownership == DiscoveryOwnership.OWNED) {
                    TextButton(
                        onClick = onAddToPlaylist,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.pm_discover_add_playlist),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                    TextButton(
                        onClick = onUpgrade,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.pm_discover_upgrade),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                } else {
                    Button(
                        onClick = onBin,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.pm_discover_bin_it),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.pm_discover_more),
                            tint = colors.onSurfaceVariant
                        )
                    }
                    DiscoveryMenu(
                        expanded = menuOpen,
                        entry = entry,
                        canOpenSource = canOpenSource,
                        onDismiss = { menuOpen = false },
                        onBin = onBin,
                        onAddToPlaylist = onAddToPlaylist,
                        onUpgrade = onUpgrade,
                        onSkip = onSkip,
                        onHideArtist = onHideArtist,
                        onOpenSource = onOpenSource
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoveryMenu(
    expanded: Boolean,
    entry: DiscoveryEntry,
    canOpenSource: Boolean,
    onDismiss: () -> Unit,
    onBin: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onUpgrade: () -> Unit,
    onSkip: () -> Unit,
    onHideArtist: () -> Unit,
    onOpenSource: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (entry.ownership == DiscoveryOwnership.OWNED) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pm_discover_add_playlist)) },
                onClick = {
                    onDismiss()
                    onAddToPlaylist()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pm_discover_upgrade)) },
                onClick = {
                    onDismiss()
                    onUpgrade()
                }
            )
        } else {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pm_discover_bin_it)) },
                onClick = {
                    onDismiss()
                    onBin()
                }
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pm_discover_skip)) },
            onClick = {
                onDismiss()
                onSkip()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pm_discover_hide_artist)) },
            onClick = {
                onDismiss()
                onHideArtist()
            }
        )
        if (canOpenSource) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pm_discover_open_source)) },
                onClick = {
                    onDismiss()
                    onOpenSource()
                }
            )
        }
    }
}

@Composable
private fun SourceBadge(source: DiscoverySource) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = sourceLabel(source),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ReasonChip(reason: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = reason,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

private fun sourceLabel(source: DiscoverySource): String = when (source) {
    DiscoverySource.LOCAL -> "Your Bin"
    DiscoverySource.YOUTUBE -> "YouTube"
    DiscoverySource.SOUNDCLOUD -> "SoundCloud"
    DiscoverySource.BANDCAMP -> "Bandcamp"
    DiscoverySource.DEEZER -> "Deezer"
    DiscoverySource.LASTFM -> "Last.fm"
    DiscoverySource.DEEPSEEK -> "DeepSeek"
}
