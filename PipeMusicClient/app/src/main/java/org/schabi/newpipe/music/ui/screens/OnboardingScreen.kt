package org.schabi.newpipe.music.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.schabi.newpipe.R
import org.schabi.newpipe.music.MusicGraph
import org.schabi.newpipe.music.data.MusicLocale
import org.schabi.newpipe.music.data.ThemePresets
import org.schabi.newpipe.music.ui.components.AuroraBackground
import org.schabi.newpipe.music.ui.components.GlassCard
import org.schabi.newpipe.music.ui.viewmodel.GitHubSyncViewModel

/** Pages of the first-launch guide, in order. */
enum class OnboardingStep { WELCOME, LANGUAGE, APPEARANCE, SYNC, DONE }

/**
 * First-launch guide: welcome, language, look, optional GitHub sync, done. The current step is
 * saved, so it survives the activity being recreated when the language changes.
 */
@Composable
fun OnboardingScreen(
    language: String,
    onLanguageChange: (String) -> Unit,
    onFinish: () -> Unit
) {
    val steps = OnboardingStep.entries
    var index by rememberSaveable { mutableIntStateOf(0) }
    val step = steps[index]
    val syncViewModel: GitHubSyncViewModel = viewModel()
    val sync by syncViewModel.sync.collectAsStateWithLifecycle()
    val connect by syncViewModel.connect.collectAsStateWithLifecycle()
    DisposableEffect(syncViewModel) { onDispose { syncViewModel.clearConnectMessage() } }

    BackHandler(enabled = index > 0 && !connect.connecting) { index -= 1 }

    AuroraBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StepDots(count = steps.size, current = index, modifier = Modifier.padding(start = 10.dp))
                Spacer(Modifier.weight(1f))
                if (step != OnboardingStep.DONE) {
                    TextButton(onClick = onFinish, enabled = !connect.connecting) {
                        Text(stringResource(R.string.pm_onboarding_skip_all))
                    }
                }
            }

            AnimatedContent(
                targetState = index,
                transitionSpec = {
                    val forward = targetState > initialState
                    (slideInHorizontally { if (forward) it / 4 else -it / 4 } + fadeIn())
                        .togetherWith(slideOutHorizontally { if (forward) -it / 4 else it / 4 } + fadeOut())
                },
                label = "onboarding",
                modifier = Modifier.weight(1f)
            ) { shown ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (steps[shown]) {
                        OnboardingStep.WELCOME -> WelcomeStep()
                        OnboardingStep.LANGUAGE -> LanguageStep(language, onLanguageChange)
                        OnboardingStep.APPEARANCE -> AppearanceStep()
                        OnboardingStep.SYNC -> SyncStep(syncViewModel)
                        OnboardingStep.DONE -> DoneStep(syncConnected = sync.configured)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (index > 0) {
                    TextButton(onClick = { index -= 1 }, enabled = !connect.connecting) {
                        Text(stringResource(R.string.pm_action_back))
                    }
                }
                Spacer(Modifier.weight(1f))
                val label = when {
                    step == OnboardingStep.DONE -> R.string.pm_onboarding_start
                    step == OnboardingStep.SYNC && !sync.configured -> R.string.pm_onboarding_skip_step
                    else -> R.string.pm_onboarding_next
                }
                Button(
                    onClick = {
                        if (step == OnboardingStep.DONE) onFinish() else index += 1
                    },
                    enabled = !connect.connecting
                ) {
                    Text(stringResource(label))
                }
            }
        }
    }
}

@Composable
private fun StepDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(if (i == current) 22.dp else 8.dp)
                    .clip(CircleShape)
                    .background(if (i <= current) colors.primary else colors.outlineVariant)
            )
        }
    }
}

@Composable
private fun StepHeader(icon: ImageVector, title: String, body: String) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .padding(top = 18.dp)
            .size(64.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(colors.primary, colors.tertiary))),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
    }
    Text(text = title, style = MaterialTheme.typography.headlineMedium, color = colors.onSurface)
    Text(text = body, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
}

@Composable
private fun WelcomeStep() {
    StepHeader(
        icon = Icons.Rounded.MusicNote,
        title = stringResource(R.string.pm_onboarding_welcome_title),
        body = stringResource(R.string.pm_onboarding_welcome_body)
    )
    Feature(
        Icons.Rounded.Search,
        stringResource(R.string.pm_onboarding_feature_search),
        stringResource(R.string.pm_onboarding_feature_search_sub)
    )
    Feature(
        Icons.Rounded.DownloadForOffline,
        stringResource(R.string.pm_onboarding_feature_offline),
        stringResource(R.string.pm_onboarding_feature_offline_sub)
    )
    Feature(
        Icons.Rounded.CloudSync,
        stringResource(R.string.pm_onboarding_feature_sync),
        stringResource(R.string.pm_onboarding_feature_sync_sub)
    )
}

@Composable
private fun Feature(icon: ImageVector, title: String, subtitle: String) {
    val colors = MaterialTheme.colorScheme
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LanguageStep(language: String, onLanguageChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    StepHeader(
        icon = Icons.Rounded.Language,
        title = stringResource(R.string.pm_onboarding_language_title),
        body = stringResource(R.string.pm_onboarding_language_body)
    )
    val options = listOf(
        MusicLocale.SYSTEM to R.string.pm_language_system,
        MusicLocale.ENGLISH to R.string.pm_language_english,
        MusicLocale.CHINESE to R.string.pm_language_chinese,
        MusicLocale.JAPANESE to R.string.pm_language_japanese,
        MusicLocale.GERMAN to R.string.pm_language_german,
        MusicLocale.SPANISH to R.string.pm_language_spanish,
        MusicLocale.FRENCH to R.string.pm_language_french,
        MusicLocale.RUSSIAN to R.string.pm_language_russian
    )
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        options.forEach { (tag, label) ->
            val selected = tag == language
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { if (!selected) onLanguageChange(tag) }
                    .padding(vertical = 11.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (selected) colors.primary else colors.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (selected) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.primary)
                }
            }
        }
    }
}

@Composable
private fun AppearanceStep() {
    val colors = MaterialTheme.colorScheme
    val config by MusicGraph.preferences.theme.collectAsStateWithLifecycle()
    StepHeader(
        icon = Icons.Rounded.Palette,
        title = stringResource(R.string.pm_onboarding_theme_title),
        body = stringResource(R.string.pm_onboarding_theme_body)
    )
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        ThemePresets.all.chunked(4).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                row.forEach { preset ->
                    val selected = config.customSeed == null && config.presetId == preset.id
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                MusicGraph.preferences.updateTheme {
                                    it.copy(presetId = preset.id, customSeed = null, dynamicColor = false)
                                }
                            }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(preset.gradientStart), Color(preset.gradientEnd))
                                    )
                                )
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) colors.onSurface else Color.White.copy(alpha = 0.15f),
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(preset.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                0 to R.string.pm_theme_mode_system,
                1 to R.string.pm_theme_mode_light,
                2 to R.string.pm_theme_mode_dark
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = config.darkMode == mode,
                    onClick = { MusicGraph.preferences.updateTheme { it.copy(darkMode = mode) } },
                    label = { Text(stringResource(label)) }
                )
            }
        }
    }
}

@Composable
private fun SyncStep(viewModel: GitHubSyncViewModel) {
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    StepHeader(
        icon = Icons.Rounded.CloudSync,
        title = stringResource(R.string.pm_onboarding_sync_title),
        body = stringResource(R.string.pm_onboarding_sync_body)
    )
    if (sync.configured) {
        GitHubSyncStatus(
            state = sync,
            onSyncNow = viewModel::syncNow,
            onAutoSyncChange = viewModel::setAutoSync,
            onDisconnect = viewModel::disconnect,
            showActions = false
        )
    } else {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            GitHubConnectForm(viewModel = viewModel)
        }
    }
}

@Composable
private fun DoneStep(syncConnected: Boolean) {
    StepHeader(
        icon = Icons.Rounded.CheckCircle,
        title = stringResource(R.string.pm_onboarding_done_title),
        body = stringResource(
            if (syncConnected) R.string.pm_onboarding_done_body_synced
            else R.string.pm_onboarding_done_body
        )
    )
}
