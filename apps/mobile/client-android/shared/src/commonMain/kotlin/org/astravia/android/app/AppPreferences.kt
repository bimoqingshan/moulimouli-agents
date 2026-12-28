package org.astravia.android.app

import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.work.NotificationPrefs

enum class ThemeMode {
    System,
    Light,
    Dark,
    ;

    companion object {
        fun fromStorage(value: String?): ThemeMode =
            entries.firstOrNull { it.name == value } ?: Light
    }
}

enum class TextScale(val factor: Float) {
    Small(0.9f),
    Standard(1.0f),
    Large(1.15f),
    ExtraLarge(1.3f),
    ;

    companion object {
        fun fromStorage(value: String?): TextScale =
            entries.firstOrNull { it.name == value } ?: Standard
    }
}

/** The app's own preferences; the desktop link keeps its settings in the mirror. */
class AppPreferences(
    private val settings: Settings = Settings(),
) {
    private val _themeMode = MutableStateFlow(ThemeMode.fromStorage(settings.getStringOrNull(KEY_THEME)))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _textScale = MutableStateFlow(TextScale.fromStorage(settings.getStringOrNull(KEY_TEXT_SCALE)))
    val textScale: StateFlow<TextScale> = _textScale.asStateFlow()

    private val _appMode = MutableStateFlow(AppMode.fromStorage(settings.getStringOrNull(KEY_APP_MODE)))
    val appMode: StateFlow<AppMode?> = _appMode.asStateFlow()

    private val _defaultLaunchMode = MutableStateFlow(AppMode.fromStorage(settings.getStringOrNull(KEY_DEFAULT_LAUNCH_MODE)) ?: AppMode.Cloud)
    val defaultLaunchMode: StateFlow<AppMode> = _defaultLaunchMode.asStateFlow()

    private val _openNewChatOnLaunch = MutableStateFlow(settings.getBooleanOrNull(KEY_OPEN_NEW_CHAT_ON_LAUNCH) ?: false)
    val openNewChatOnLaunch: StateFlow<Boolean> = _openNewChatOnLaunch.asStateFlow()

    private val _voiceAutoRead = MutableStateFlow(settings.getBooleanOrNull(KEY_VOICE_AUTO_READ) ?: false)
    val voiceAutoRead: StateFlow<Boolean> = _voiceAutoRead.asStateFlow()

    private val _voiceRate = MutableStateFlow(settings.getFloatOrNull(KEY_VOICE_RATE) ?: 1.0f)
    val voiceRate: StateFlow<Float> = _voiceRate.asStateFlow()

    private val _cloudMemoryEnabled = MutableStateFlow(settings.getBooleanOrNull(KEY_CLOUD_MEMORY_ENABLED) ?: true)
    val cloudMemoryEnabled: StateFlow<Boolean> = _cloudMemoryEnabled.asStateFlow()

    private val _cloudMemoryText = MutableStateFlow(settings.getStringOrNull(KEY_CLOUD_MEMORY_TEXT).orEmpty())
    val cloudMemoryText: StateFlow<String> = _cloudMemoryText.asStateFlow()

    private val _backgroundLink = MutableStateFlow(settings.getBooleanOrNull(KEY_BACKGROUND_LINK) ?: false)

    /** Keeps the desktop link up while the app is in the background, to notify about sessions. */
    val backgroundLink: StateFlow<Boolean> = _backgroundLink.asStateFlow()

    private val _notifications =
        MutableStateFlow(
            settings.getStringOrNull(KEY_NOTIFICATIONS)
                ?.let { runCatching { json.decodeFromString(NotificationPrefs.serializer(), it) }.getOrNull() }
                ?: NotificationPrefs(),
        )

    /** Which session news becomes a notification, and when it arrives quietly. */
    val notifications: StateFlow<NotificationPrefs> = _notifications.asStateFlow()

    /**
     * The phone identity builds before the desktop mirror kept here; read once so
     * [org.astravia.android.domain.remote.pairing.PairingStore] can adopt it.
     */
    val legacyRemoteIdentitySecret: String?
        get() = settings.getStringOrNull(KEY_REMOTE_IDENTITY)?.takeIf { it.isNotBlank() }

    fun setThemeMode(mode: ThemeMode) {
        settings[KEY_THEME] = mode.name
        _themeMode.value = mode
    }

    fun setTextScale(scale: TextScale) {
        settings[KEY_TEXT_SCALE] = scale.name
        _textScale.value = scale
    }

    fun setAppMode(mode: AppMode) {
        settings[KEY_APP_MODE] = mode.name
        _appMode.value = mode
    }

    fun setDefaultLaunchMode(mode: AppMode) {
        settings[KEY_DEFAULT_LAUNCH_MODE] = mode.name
        _defaultLaunchMode.value = mode
    }

    fun setOpenNewChatOnLaunch(enabled: Boolean) {
        settings[KEY_OPEN_NEW_CHAT_ON_LAUNCH] = enabled
        _openNewChatOnLaunch.value = enabled
    }

    fun setVoiceAutoRead(enabled: Boolean) {
        settings[KEY_VOICE_AUTO_READ] = enabled
        _voiceAutoRead.value = enabled
    }

    fun setVoiceRate(rate: Float) {
        val clamped = rate.coerceIn(0.6f, 1.6f)
        settings[KEY_VOICE_RATE] = clamped
        _voiceRate.value = clamped
    }

    fun setCloudMemoryEnabled(enabled: Boolean) {
        settings[KEY_CLOUD_MEMORY_ENABLED] = enabled
        _cloudMemoryEnabled.value = enabled
    }

    fun setCloudMemoryText(text: String) {
        settings[KEY_CLOUD_MEMORY_TEXT] = text
        _cloudMemoryText.value = text
    }

    fun setBackgroundLink(enabled: Boolean) {
        settings[KEY_BACKGROUND_LINK] = enabled
        _backgroundLink.value = enabled
    }

    fun setNotifications(update: (NotificationPrefs) -> NotificationPrefs) {
        val next = update(_notifications.value)
        settings[KEY_NOTIFICATIONS] = json.encodeToString(NotificationPrefs.serializer(), next)
        _notifications.value = next
    }

    companion object {
        private const val KEY_NOTIFICATIONS = "astravia.prefs.notifications"
        // Every field is written, so a later change of a default never changes a saved choice.
        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
        private const val KEY_APP_MODE = "moulimouli.prefs.app_mode"
        private const val KEY_DEFAULT_LAUNCH_MODE = "moulimouli.prefs.default_launch_mode"
        private const val KEY_OPEN_NEW_CHAT_ON_LAUNCH = "moulimouli.prefs.open_new_chat_on_launch"
        private const val KEY_TEXT_SCALE = "moulimouli.prefs.text_scale"
        private const val KEY_VOICE_AUTO_READ = "moulimouli.prefs.voice_auto_read"
        private const val KEY_VOICE_RATE = "moulimouli.prefs.voice_rate"
        private const val KEY_CLOUD_MEMORY_ENABLED = "moulimouli.prefs.cloud_memory_enabled"
        private const val KEY_CLOUD_MEMORY_TEXT = "moulimouli.prefs.cloud_memory_text"
        private const val KEY_BACKGROUND_LINK = "astravia.prefs.background_link"
        private const val KEY_THEME = "astravia.prefs.theme"
        private const val KEY_REMOTE_IDENTITY = "astravia.prefs.remote_identity_v2"
    }
}
