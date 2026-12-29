package org.schabi.newpipe.music.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R

data class MusicTab(
    val labelRes: Int,
    val icon: ImageVector
)

val MusicTabs = listOf(
    MusicTab(R.string.pm_tab_discover, Icons.Rounded.Home),
    MusicTab(R.string.pm_tab_search, Icons.Rounded.Search),
    MusicTab(R.string.pm_tab_library, Icons.Rounded.LibraryMusic),
    MusicTab(R.string.pm_tab_playlists, Icons.Rounded.QueueMusic),
    MusicTab(R.string.pm_tab_profile, Icons.Rounded.Person)
)

/**
 * Spotify-style bottom navigation: a flat black bar with white active items and gray inactive
 * items. No floating pill, so the mini-player above it reads as the now-playing dock.
 */
@Composable
fun MusicBottomBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.background,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = colors.outlineVariant.copy(alpha = 0.35f)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .padding(top = 7.dp, bottom = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MusicTabs.forEachIndexed { index, tab ->
                    val active = index == selected
                    val label = stringResource(tab.labelRes)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .selectable(
                                selected = active,
                                onClick = { onSelect(index) },
                                role = Role.Tab
                            )
                            .padding(vertical = 1.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = label,
                            tint = if (active) {
                                colors.onSurface
                            } else {
                                colors.onSurfaceVariant.copy(alpha = 0.78f)
                            },
                            modifier = Modifier.size(23.dp)
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) {
                                colors.onSurface
                            } else {
                                colors.onSurfaceVariant.copy(alpha = 0.78f)
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
