package org.schabi.newpipe.music.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.R
import org.schabi.newpipe.music.download.DownloadPathTemplate
import org.schabi.newpipe.music.download.DownloadRuleKeys
import org.schabi.newpipe.music.download.DownloadRuleResolver
import org.schabi.newpipe.music.quality.PlaybackSource
import org.schabi.newpipe.music.quality.SourcePriorityResolver
import java.util.Calendar
import java.util.Locale

data class ThemeConfig(
    val presetId: String = "emerald",
    val customSeed: Int? = null,
    /** 0 = follow system, 1 = light, 2 = dark. The music shell is dark-first. */
    val darkMode: Int = 2,
    val amoled: Boolean = false,
    val dynamicColor: Boolean = false,
    val artworkTint: Boolean = true
)

data class ThemePreset(
    val id: String,
    val labelRes: Int,
    val seed: Int,
    val gradientStart: Int,
    val gradientEnd: Int
)

object ThemePresets {
    val all = listOf(
        ThemePreset("emerald", R.string.pm_preset_emerald, 0xFF1DB954.toInt(), 0xFF1DB954.toInt(), 0xFF4DD07B.toInt()),
        ThemePreset("aurora", R.string.pm_preset_aurora, 0xFF7C5CFF.toInt(), 0xFF7C5CFF.toInt(), 0xFF4DA3FF.toInt()),
        ThemePreset("sunset", R.string.pm_preset_sunset, 0xFFFF7A6B.toInt(), 0xFFFF7A6B.toInt(), 0xFFFFC857.toInt()),
        ThemePreset("forest", R.string.pm_preset_forest, 0xFF3DDC97.toInt(), 0xFF3DDC97.toInt(), 0xFF4DA3FF.toInt()),
        ThemePreset("ocean", R.string.pm_preset_ocean, 0xFF4DA3FF.toInt(), 0xFF4DA3FF.toInt(), 0xFF3DDC97.toInt()),
        ThemePreset("lavender", R.string.pm_preset_lavender, 0xFFB388FF.toInt(), 0xFFB388FF.toInt(), 0xFFFF8ACB.toInt()),
        ThemePreset("rose", R.string.pm_preset_rose, 0xFFFF6FA5.toInt(), 0xFFFF6FA5.toInt(), 0xFFFF9A8B.toInt()),
        ThemePreset("amber", R.string.pm_preset_amber, 0xFFFFC857.toInt(), 0xFFFFC857.toInt(), 0xFFFF7A6B.toInt()),
        ThemePreset("graphite", R.string.pm_preset_graphite, 0xFF8A94A6.toInt(), 0xFF8A94A6.toInt(), 0xFFB0BACB.toInt())
    )

    fun find(id: String): ThemePreset = all.firstOrNull { it.id == id } ?: all.first()
}

data class QueueSnapshot(
    val ids: List<Long>,
    val index: Int,
    val positionMs: Long,
    val repeatMode: Int,
    val shuffle: Boolean
)

class MusicPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("pipemusic_prefs", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(readTheme())
    val theme: StateFlow<ThemeConfig> = _theme.asStateFlow()

    private val _sourcePriority = MutableStateFlow(readSourcePriority())
    /** User order for cross-source selection; always contains every [PlaybackSource]. */
    val sourcePriority: StateFlow<List<PlaybackSource>> = _sourcePriority.asStateFlow()

    private val _downloadQuality = MutableStateFlow(prefs.getString(KEY_QUALITY, "high") ?: "high")
    val downloadQuality: StateFlow<String> = _downloadQuality.asStateFlow()

    private val _downloadAudioTemplate = MutableStateFlow(
        prefs.getString(KEY_AUDIO_TEMPLATE, DownloadPathTemplate.DEFAULT_AUDIO)
            ?: DownloadPathTemplate.DEFAULT_AUDIO
    )
    val downloadAudioTemplate: StateFlow<String> = _downloadAudioTemplate.asStateFlow()

    private val _downloadVideoTemplate = MutableStateFlow(
        prefs.getString(KEY_VIDEO_TEMPLATE, DownloadPathTemplate.DEFAULT_VIDEO)
            ?: DownloadPathTemplate.DEFAULT_VIDEO
    )
    val downloadVideoTemplate: StateFlow<String> = _downloadVideoTemplate.asStateFlow()

    private val _askWhereToDownload = MutableStateFlow(
        prefs.getBoolean(KEY_ASK_WHERE_DOWNLOAD, false)
    )
    val askWhereToDownload: StateFlow<Boolean> = _askWhereToDownload.asStateFlow()

    private val _downloadRules = MutableStateFlow(readDownloadRules())
    /** Sparse overrides keyed by [DownloadRuleKeys] (playlist, playlist name, channel). */
    val downloadRules: StateFlow<Map<String, String>> = _downloadRules.asStateFlow()

    private val _preferredService = MutableStateFlow(prefs.getInt(KEY_SERVICE, 0))
    val preferredService: StateFlow<Int> = _preferredService.asStateFlow()

    private val _appVolume = MutableStateFlow(
        prefs.getFloat(KEY_APP_VOLUME, 1f).coerceIn(0f, 1f)
    )
    /** In-app playback gain, independent of the device's system media volume. */
    val appVolume: StateFlow<Float> = _appVolume.asStateFlow()

    fun setAppVolume(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        prefs.edit().putFloat(KEY_APP_VOLUME, clamped).apply()
        _appVolume.value = clamped
    }

    fun appVolumeBeforeMute(): Float =
        prefs.getFloat(KEY_APP_VOLUME_BEFORE_MUTE, 1f).coerceIn(0f, 1f)

    fun setAppVolumeBeforeMute(value: Float) {
        prefs.edit().putFloat(KEY_APP_VOLUME_BEFORE_MUTE, value.coerceIn(0f, 1f)).apply()
    }

    private val _language = MutableStateFlow(
        prefs.getString(KEY_LANGUAGE, MusicLocale.SYSTEM) ?: MusicLocale.SYSTEM
    )
    val language: StateFlow<String> = _language.asStateFlow()

    private fun readSourcePriority(): List<PlaybackSource> =
        SourcePriorityResolver.parsePreference(prefs.getString(KEY_SOURCE_PRIORITY, null))

    fun setSourcePriority(priority: List<PlaybackSource>) {
        val normalized = SourcePriorityResolver.normalize(priority)
        prefs.edit()
            .putString(KEY_SOURCE_PRIORITY, SourcePriorityResolver.serializePreference(normalized))
            .apply()
        _sourcePriority.value = normalized
    }

    /**
     * Optional per-track or per-playlist source override, stored as `track:<id>` or
     * `playlist:<id>`. A null source clears the override. Playback works without an override and
     * falls back to the configured priority when the overridden source has no candidate.
     */
    fun sourceOverride(key: String): PlaybackSource? =
        PlaybackSource.fromKey(prefs.getString(KEY_SOURCE_OVERRIDE_PREFIX + key, null))

    fun setSourceOverride(key: String, source: PlaybackSource?) {
        val editor = prefs.edit()
        if (source == null) {
            editor.remove(KEY_SOURCE_OVERRIDE_PREFIX + key).apply()
        } else {
            editor.putString(KEY_SOURCE_OVERRIDE_PREFIX + key, source.key).apply()
        }
    }

    fun trackSourceOverride(trackId: Long): PlaybackSource? = sourceOverride("track:$trackId")

    fun setTrackSourceOverride(trackId: Long, source: PlaybackSource?) =
        setSourceOverride("track:$trackId", source)

    fun playlistSourceOverride(playlistId: Long): PlaybackSource? =
        sourceOverride("playlist:$playlistId")

    fun setPlaylistSourceOverride(playlistId: Long, source: PlaybackSource?) =
        setSourceOverride("playlist:$playlistId", source)

    private fun readTheme(): ThemeConfig = ThemeConfig(
        presetId = prefs.getString(KEY_PRESET, "emerald") ?: "emerald",
        customSeed = if (prefs.getBoolean(KEY_HAS_CUSTOM_SEED, false)) {
            prefs.getInt(KEY_CUSTOM_SEED, 0)
        } else {
            null
        },
        darkMode = prefs.getInt(KEY_DARK_MODE, 2),
        amoled = prefs.getBoolean(KEY_AMOLED, false),
        dynamicColor = prefs.getBoolean(KEY_DYNAMIC, false),
        artworkTint = prefs.getBoolean(KEY_ARTWORK_TINT, true)
    )

    fun updateTheme(transform: (ThemeConfig) -> ThemeConfig) {
        val updated = transform(_theme.value)
        prefs.edit()
            .putString(KEY_PRESET, updated.presetId)
            .putInt(KEY_CUSTOM_SEED, updated.customSeed ?: 0)
            .putBoolean(KEY_HAS_CUSTOM_SEED, updated.customSeed != null)
            .putInt(KEY_DARK_MODE, updated.darkMode)
            .putBoolean(KEY_AMOLED, updated.amoled)
            .putBoolean(KEY_DYNAMIC, updated.dynamicColor)
            .putBoolean(KEY_ARTWORK_TINT, updated.artworkTint)
            .apply()
        _theme.value = updated
    }

    fun setCustomSeed(seed: Int?) {
        updateTheme { it.copy(customSeed = seed) }
    }

    fun setDownloadQuality(quality: String) {
        prefs.edit().putString(KEY_QUALITY, quality).apply()
        _downloadQuality.value = quality
    }

    fun setDownloadAudioTemplate(template: String) {
        val clean = template.trim()
        prefs.edit().putString(KEY_AUDIO_TEMPLATE, clean).apply()
        _downloadAudioTemplate.value = clean
    }

    fun setDownloadVideoTemplate(template: String) {
        val clean = template.trim()
        prefs.edit().putString(KEY_VIDEO_TEMPLATE, clean).apply()
        _downloadVideoTemplate.value = clean
    }

    fun setAskWhereToDownload(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ASK_WHERE_DOWNLOAD, enabled).apply()
        _askWhereToDownload.value = enabled
    }

    fun setDownloadRule(key: String, template: String?) {
        val next = _downloadRules.value.toMutableMap()
        val clean = template?.trim()
        if (clean.isNullOrEmpty()) {
            next.remove(key)
        } else {
            next[key] = clean
        }
        persistDownloadRules(next)
        _downloadRules.value = next.toMap()
    }

    fun clearDownloadRule(key: String) = setDownloadRule(key, null)

    fun playlistDownloadRule(playlistId: Long): String? =
        _downloadRules.value[DownloadRuleKeys.playlist(playlistId)]

    fun channelDownloadRule(channelName: String): String? =
        _downloadRules.value[DownloadRuleKeys.channel(channelName)]

    /** Template used for a specific play or batch, applying rules in specificity order. */
    fun resolveAudioTemplate(
        playlistId: Long? = null,
        playlistName: String? = null,
        channelName: String? = null
    ): String = DownloadRuleResolver.resolve(
        defaultTemplate = _downloadAudioTemplate.value,
        rules = _downloadRules.value,
        playlistId = playlistId,
        playlistName = playlistName,
        channelName = channelName
    )

    private fun readDownloadRules(): Map<String, String> {
        val raw = prefs.getString(KEY_DOWNLOAD_RULES, null) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            val result = LinkedHashMap<String, String>()
            for (key in json.keys()) {
                val value = json.optString(key, "").trim()
                if (value.isNotEmpty()) {
                    result[key] = value
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun persistDownloadRules(rules: Map<String, String>) {
        prefs.edit().putString(KEY_DOWNLOAD_RULES, JSONObject(rules).toString()).apply()
    }

    fun setPreferredService(serviceId: Int) {
        prefs.edit().putInt(KEY_SERVICE, serviceId).apply()
        _preferredService.value = serviceId
    }

    fun setLanguage(tag: String) {
        prefs.edit().putString(KEY_LANGUAGE, tag).apply()
        _language.value = tag
    }

    private val _autoUpdateCheck = MutableStateFlow(prefs.getBoolean(KEY_AUTO_UPDATE, true))
    val autoUpdateCheck: StateFlow<Boolean> = _autoUpdateCheck.asStateFlow()

    fun setAutoUpdateCheck(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply()
        _autoUpdateCheck.value = enabled
    }

    private val _groupParts = MutableStateFlow(prefs.getBoolean(KEY_GROUP_PARTS, true))

    /** Whether the parts of a multi-part video show as one entry in the library and playlists. */
    val groupParts: StateFlow<Boolean> = _groupParts.asStateFlow()

    fun setGroupParts(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GROUP_PARTS, enabled).apply()
        _groupParts.value = enabled
    }

    private val _onboardingDone = MutableStateFlow(prefs.getBoolean(KEY_ONBOARDING_DONE, false))

    /** Whether the first-launch guide was finished or skipped. */
    val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    fun setOnboardingDone(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
        _onboardingDone.value = done
    }

    var lastUpdateCheck: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, value).apply()

    /** Release version the user chose to skip; automatic checks stay quiet about it. */
    var skippedUpdateVersion: String?
        get() = prefs.getString(KEY_SKIPPED_UPDATE, null)
        set(value) = prefs.edit().putString(KEY_SKIPPED_UPDATE, value).apply()

    fun saveQueue(snapshot: QueueSnapshot) {
        val json = JSONObject().apply {
            put("ids", JSONArray(snapshot.ids))
            put("index", snapshot.index)
            put("position", snapshot.positionMs)
            put("repeat", snapshot.repeatMode)
            put("shuffle", snapshot.shuffle)
        }
        prefs.edit().putString(KEY_QUEUE, json.toString()).apply()
    }

    fun loadQueue(): QueueSnapshot? {
        val raw = prefs.getString(KEY_QUEUE, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val array = json.optJSONArray("ids") ?: JSONArray()
            val ids = ArrayList<Long>(array.length())
            for (i in 0 until array.length()) {
                ids.add(array.optLong(i))
            }
            QueueSnapshot(
                ids = ids,
                index = json.optInt("index", 0),
                positionMs = json.optLong("position", 0),
                repeatMode = json.optInt("repeat", 2),
                shuffle = json.optBoolean("shuffle", false)
            )
        }.getOrNull()
    }

    fun clearQueue() {
        prefs.edit().remove(KEY_QUEUE).apply()
    }

    // ---- DeepSeek metadata enrichment ----

    private val _deepseekEnabled = MutableStateFlow(prefs.getBoolean(KEY_DEEPSEEK_ENABLED, false))
    val deepseekEnabled: StateFlow<Boolean> = _deepseekEnabled.asStateFlow()

    fun setDeepseekEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEEPSEEK_ENABLED, enabled).apply()
        _deepseekEnabled.value = enabled
    }

    private val _deepseekModel = MutableStateFlow(
        prefs.getString(KEY_DEEPSEEK_MODEL, DEFAULT_DEEPSEEK_MODEL)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_DEEPSEEK_MODEL
    )
    val deepseekModel: StateFlow<String> = _deepseekModel.asStateFlow()

    fun setDeepseekModel(model: String) {
        val clean = model.trim().ifEmpty { DEFAULT_DEEPSEEK_MODEL }
        prefs.edit().putString(KEY_DEEPSEEK_MODEL, clean).apply()
        _deepseekModel.value = clean
    }

    private val _deepseekMonthlyTokenCap = MutableStateFlow(
        prefs.getLong(KEY_DEEPSEEK_MONTHLY_CAP, DEFAULT_DEEPSEEK_MONTHLY_TOKEN_CAP)
    )
    val deepseekMonthlyTokenCap: StateFlow<Long> = _deepseekMonthlyTokenCap.asStateFlow()

    fun setDeepseekMonthlyTokenCap(cap: Long) {
        val clean = cap.coerceAtLeast(0L)
        prefs.edit().putLong(KEY_DEEPSEEK_MONTHLY_CAP, clean).apply()
        _deepseekMonthlyTokenCap.value = clean
    }

    private val _deepseekTokensUsed = MutableStateFlow(deepseekTokensUsedThisMonth())
    val deepseekTokensUsed: StateFlow<Long> = _deepseekTokensUsed.asStateFlow()

    /** Tokens consumed in the current calendar month; resets automatically at month rollover. */
    fun deepseekTokensUsedThisMonth(now: Long = System.currentTimeMillis()): Long {
        val month = monthKey(now)
        if (prefs.getString(KEY_DEEPSEEK_USAGE_MONTH, null) != month) {
            return 0L
        }
        return prefs.getLong(KEY_DEEPSEEK_USAGE_TOKENS, 0L).coerceAtLeast(0L)
    }

    @Synchronized
    fun addDeepseekTokens(tokens: Long, now: Long = System.currentTimeMillis()) {
        val month = monthKey(now)
        val current = deepseekTokensUsedThisMonth(now)
        val total = current + tokens.coerceAtLeast(0L)
        prefs.edit()
            .putString(KEY_DEEPSEEK_USAGE_MONTH, month)
            .putLong(KEY_DEEPSEEK_USAGE_TOKENS, total)
            .apply()
        _deepseekTokensUsed.value = if (month == monthKey()) total else 0L
    }

    private val _deepseekLastError = MutableStateFlow(
        prefs.getString(KEY_DEEPSEEK_LAST_ERROR, null)
    )
    val deepseekLastError: StateFlow<String?> = _deepseekLastError.asStateFlow()

    fun setDeepseekLastError(message: String?) {
        if (message == null) {
            prefs.edit().remove(KEY_DEEPSEEK_LAST_ERROR).apply()
        } else {
            prefs.edit().putString(KEY_DEEPSEEK_LAST_ERROR, message).apply()
        }
        _deepseekLastError.value = message
    }

    private val _commandVoiceEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_COMMAND_VOICE, true)
    )
    val commandVoiceEnabled: StateFlow<Boolean> = _commandVoiceEnabled.asStateFlow()

    fun setCommandVoiceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMMAND_VOICE, enabled).apply()
        _commandVoiceEnabled.value = enabled
    }

    private val _commandAiEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_COMMAND_AI, true)
    )
    val commandAiEnabled: StateFlow<Boolean> = _commandAiEnabled.asStateFlow()

    fun setCommandAiEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMMAND_AI, enabled).apply()
        _commandAiEnabled.value = enabled
    }

    private val _commandConfirmDestructive = MutableStateFlow(
        prefs.getBoolean(KEY_COMMAND_CONFIRM, true)
    )
    val commandConfirmDestructive: StateFlow<Boolean> =
        _commandConfirmDestructive.asStateFlow()

    fun setCommandConfirmDestructive(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMMAND_CONFIRM, enabled).apply()
        _commandConfirmDestructive.value = enabled
    }

    private fun monthKey(now: Long = System.currentTimeMillis()): String {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = now
        return String.format(
            Locale.ROOT,
            "%04d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1
        )
    }

    private companion object {
        const val DEFAULT_DEEPSEEK_MODEL = "deepseek-chat"
        const val DEFAULT_DEEPSEEK_MONTHLY_TOKEN_CAP = 200_000L
        const val KEY_PRESET = "theme_preset"
        const val KEY_SOURCE_PRIORITY = "source_priority"
        const val KEY_AUDIO_TEMPLATE = "download_audio_template"
        const val KEY_VIDEO_TEMPLATE = "download_video_template"
        const val KEY_ASK_WHERE_DOWNLOAD = "download_ask_where"
        const val KEY_DOWNLOAD_RULES = "download_rules"
        const val KEY_SOURCE_OVERRIDE_PREFIX = "source_override_"
        const val KEY_CUSTOM_SEED = "theme_custom_seed"
        const val KEY_HAS_CUSTOM_SEED = "theme_has_custom_seed"
        const val KEY_DARK_MODE = "theme_dark_mode"
        const val KEY_AMOLED = "theme_amoled"
        const val KEY_DYNAMIC = "theme_dynamic"
        const val KEY_ARTWORK_TINT = "theme_artwork_tint"
        const val KEY_QUALITY = "download_quality"
        const val KEY_SERVICE = "preferred_service"
        const val KEY_LANGUAGE = "ui_language"
        const val KEY_QUEUE = "last_queue"
        const val KEY_AUTO_UPDATE = "auto_update_check"
        const val KEY_LAST_UPDATE_CHECK = "last_update_check"
        const val KEY_SKIPPED_UPDATE = "skipped_update_version"
        const val KEY_GROUP_PARTS = "group_parts"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val KEY_DEEPSEEK_ENABLED = "deepseek_enabled"
        const val KEY_DEEPSEEK_MODEL = "deepseek_model"
        const val KEY_DEEPSEEK_MONTHLY_CAP = "deepseek_monthly_token_cap"
        const val KEY_DEEPSEEK_USAGE_MONTH = "deepseek_usage_month"
        const val KEY_DEEPSEEK_USAGE_TOKENS = "deepseek_usage_tokens"
        const val KEY_DEEPSEEK_LAST_ERROR = "deepseek_last_error"
        const val KEY_APP_VOLUME = "app_volume"
        const val KEY_APP_VOLUME_BEFORE_MUTE = "app_volume_before_mute"
        const val KEY_COMMAND_VOICE = "command_voice_enabled"
        const val KEY_COMMAND_AI = "command_ai_enabled"
        const val KEY_COMMAND_CONFIRM = "command_confirm_destructive"
    }
}
