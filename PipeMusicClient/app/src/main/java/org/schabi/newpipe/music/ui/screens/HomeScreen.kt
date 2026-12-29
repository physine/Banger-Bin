package org.schabi.newpipe.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.stream.MusicService
import org.schabi.newpipe.music.ui.components.SectionTitle
import org.schabi.newpipe.music.ui.components.ServiceChip

/**
 * A small launcher: platform shortcuts are the only thing on Home. Playback, library, downloads
 * and theme controls live in their own tabs, the mini-player and Profile.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    services: List<MusicService>,
    onOpenSearch: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        SectionTitle(
            title = stringResource(R.string.pm_home_platforms),
            actionLabel = stringResource(R.string.pm_action_all),
            onAction = { onOpenSearch(0) }
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            services.forEach { service ->
                ServiceChip(
                    label = service.shortName,
                    selected = false,
                    onClick = { onOpenSearch(service.id) }
                )
            }
        }
    }
}
