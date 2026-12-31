package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.app.APP_VERSION
import org.astravia.android.app.TextScale
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.CloudOAuthPkce
import org.astravia.android.domain.cloud.CloudOnlineDesktop
import org.astravia.android.domain.cloud.DEFAULT_CLOUD_SERVER_URL
import org.astravia.android.domain.work.MirrorPreferences
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.desktop_integrations_title
import org.astravia.android.resources.ssh_title
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.filled.Extension
import org.astravia.android.resources.appearance_font_large
import org.astravia.android.resources.appearance_font_small
import org.astravia.android.resources.appearance_font_standard
import org.astravia.android.resources.appearance_font_xlarge
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_mode_cloud
import org.astravia.android.resources.cloud_mode_computer
import org.astravia.android.resources.drawer_automations
import org.astravia.android.resources.drawer_sign_in
import org.astravia.android.resources.feedback_placeholder
import org.astravia.android.resources.feedback_sent
import org.astravia.android.resources.feedback_submit
import org.astravia.android.resources.feedback_title
import org.astravia.android.resources.settings_appearance_font
import org.astravia.android.resources.settings_computer_remote
import org.astravia.android.resources.settings_default_launch_mode
import org.astravia.android.resources.settings_diagnostics_version
import org.astravia.android.resources.settings_legal_feedback
import org.astravia.android.resources.settings_legal_privacy_policy
import org.astravia.android.resources.settings_legal_title
import org.astravia.android.resources.settings_legal_user_agreement
import org.astravia.android.resources.settings_manage
import org.astravia.android.resources.settings_memory
import org.astravia.android.resources.settings_memory_off
import org.astravia.android.resources.settings_memory_on
import org.astravia.android.resources.settings_notifications
import org.astravia.android.resources.settings_open_new_chat_launch
import org.astravia.android.resources.settings_persona_models
import org.astravia.android.resources.settings_quota_manage
import org.astravia.android.resources.settings_search_chat
import org.astravia.android.resources.settings_subscribe_cta
import org.astravia.android.resources.settings_subscribe_hint
import org.astravia.android.resources.settings_title
import org.astravia.android.resources.settings_voice
import org.astravia.android.resources.work_settings_haptics
import org.astravia.android.resources.work_settings_live_thinking
import org.astravia.android.ui.cloud.rememberExternalBrowserLauncher
import org.astravia.android.ui.design.DoubleLineMenuIcon
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.MouliBrandAvatar
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.design.UserAvatarCircle
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

/**
 * Clean grouped settings center with soft gray backdrop, pure white rounded cards,
 * and colorful rounded-square icon badges.
 */
@Composable
fun SettingsScreen(
    state: MirrorState,
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    onPreferences: ((MirrorPreferences) -> MirrorPreferences) -> Unit,
    onUnpair: () -> Unit,
    onPair: () -> Unit,
    onBack: () -> Unit,
    backgroundLink: Boolean = false,
    onBackgroundLink: (Boolean) -> Unit = {},
    onOpenRemote: (() -> Unit)? = null,
    onOpenNotifications: () -> Unit = {},
    cloudUserName: String? = null,
    onCloudSignIn: (() -> Unit)? = null,
    onCloudSignOut: (() -> Unit)? = null,
    onOpenAccount: (() -> Unit)? = null,
    onOpenCloudAgent: (() -> Unit)? = null,
    onlineDesktops: List<CloudOnlineDesktop> = emptyList(),
    pairingDesktopId: String? = null,
    onConnectOnlineDesktop: (String) -> Unit = {},
    textScale: TextScale = TextScale.Standard,
    openNewChatOnLaunch: Boolean = false,
    onOpenNewChatOnLaunch: (Boolean) -> Unit = {},
    defaultLaunchMode: AppMode = AppMode.Cloud,
    onDefaultLaunchMode: (AppMode) -> Unit = {},
    cloudMemoryEnabled: Boolean = true,
    voiceRate: Float = 1.0f,
    activeModelName: String? = null,
    quotaRemainingText: String? = null,
    onOpenSubscribe: (() -> Unit)? = null,
    onOpenVoice: () -> Unit = {},
    onOpenAppearance: () -> Unit = {},
    onOpenMemory: () -> Unit = {},
    onOpenComputerSettings: () -> Unit = {},
    onOpenIntegrations: (() -> Unit)? = null,
    onOpenSsh: (() -> Unit)? = null,
    onOpenAutomations: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    cloudServerUrl: String = DEFAULT_CLOUD_SERVER_URL,
    onSubmitFeedback: suspend (String) -> Unit = {},
) {
    val extra = MaterialTheme.astraviaExtra
    val preferences = state.preferences
    val openBrowser = rememberExternalBrowserLauncher()
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var feedbackOpen by remember { mutableStateOf(false) }

    val fontLabel =
        when (textScale) {
            TextScale.Small -> stringResource(Res.string.appearance_font_small)
            TextScale.Standard -> stringResource(Res.string.appearance_font_standard)
            TextScale.Large -> stringResource(Res.string.appearance_font_large)
            TextScale.ExtraLarge -> stringResource(Res.string.appearance_font_xlarge)
        }
    val launchModeLabel =
        stringResource(if (defaultLaunchMode == AppMode.Computer) Res.string.cloud_mode_computer else Res.string.cloud_mode_cloud)

    Column(
        Modifier
            .fillMaxSize()
            .background(extra.pageBackground)
            .statusBarsPadding(),
    ) {
        // Centered title bar with double-line back/menu icon and overflow menu
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.CenterStart).testTag("settings.back"),
            ) {
                DoubleLineMenuIcon(color = MaterialTheme.colorScheme.onBackground)
            }
            Text(
                stringResource(Res.string.settings_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.align(Alignment.Center).semantics { heading() },
            )
            Box(Modifier.align(Alignment.CenterEnd)) {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreHoriz, contentDescription = null)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.settings_diagnostics_version, APP_VERSION)) },
                        onClick = { menuOpen = false },
                    )
                }
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Card 1: Profile
            SettingsCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (cloudUserName != null) onOpenAccount?.invoke() else onCloudSignIn?.invoke()
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag(if (cloudUserName != null) "settings.account" else "settings.cloudSignIn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    UserAvatarCircle(name = cloudUserName.orEmpty(), size = 46.dp)
                    Text(
                        text = cloudUserName ?: stringResource(Res.string.drawer_sign_in),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(Res.string.settings_manage),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Card 2: Subscription & Quota
            if (onOpenSubscribe != null || onOpenAccount != null) {
                SettingsCard {
                    if (onOpenSubscribe != null) {
                        SettingsNavRow(
                            leading = { SettingsIconBadge(Icons.Filled.AutoAwesome, MouliBadgeColors.Slate) },
                            title = stringResource(Res.string.settings_subscribe_cta),
                            value = stringResource(Res.string.settings_subscribe_hint),
                            onClick = onOpenSubscribe,
                        )
                        SettingsRowDivider()
                    }
                    SettingsNavRow(
                        leading = { SettingsIconBadge(Icons.Filled.Speed, MouliBadgeColors.Blue) },
                        title = stringResource(Res.string.settings_quota_manage),
                        value = quotaRemainingText,
                        onClick = {
                            if (cloudUserName != null) onOpenAccount?.invoke() else onCloudSignIn?.invoke()
                        },
                    )
                }
            }

            // Card 3: Persona, Voice, Appearance, Memory, Notifications
            SettingsCard {
                if (onOpenCloudAgent != null) {
                    SettingsNavRow(
                        leading = { MouliBrandAvatar(size = 30.dp, showBackdrop = true) },
                        title = stringResource(Res.string.settings_persona_models),
                        value = activeModelName,
                        tag = "settings.cloudAgent",
                        onClick = onOpenCloudAgent,
                    )
                    SettingsRowDivider()
                }
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Filled.VolumeUp, MouliBadgeColors.Violet) },
                    title = stringResource(Res.string.settings_voice),
                    value = "${formatRate(voiceRate)}x",
                    onClick = onOpenVoice,
                )
                SettingsRowDivider()
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Filled.TextFields, MouliBadgeColors.Slate) },
                    title = stringResource(Res.string.settings_appearance_font),
                    value = fontLabel,
                    onClick = onOpenAppearance,
                )
                SettingsRowDivider()
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Filled.Psychology, MouliBadgeColors.Blue) },
                    title = stringResource(Res.string.settings_memory),
                    value = stringResource(if (cloudMemoryEnabled) Res.string.settings_memory_on else Res.string.settings_memory_off),
                    showStatusDot = cloudMemoryEnabled,
                    onClick = onOpenMemory,
                )
                SettingsRowDivider()
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Filled.Notifications, MouliBadgeColors.Violet) },
                    title = stringResource(Res.string.settings_notifications),
                    tag = "settings.notifications",
                    onClick = onOpenNotifications,
                )
            }

            // Card 4: Computer Sync & Productivity Tools
            SettingsCard {
                val computerSummary =
                    when {
                        state.paired && state.online -> state.desktop?.desktopName.orEmpty()
                        state.paired -> state.desktop?.desktopName.orEmpty()
                        else -> null
                    }
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Filled.DesktopWindows, MouliBadgeColors.Blue) },
                    title = stringResource(Res.string.settings_computer_remote),
                    value = computerSummary,
                    showStatusDot = state.paired && state.online,
                    statusDotColor = MaterialTheme.workColors.green,
                    tag = "settings.computer",
                    onClick = onOpenComputerSettings,
                )
                if (state.paired && state.online && state.link.desktop?.canManageSsh == true && onOpenSsh != null) {
                    SettingsRowDivider()
                    SettingsNavRow(
                        leading = { SettingsIconBadge(Icons.Outlined.Terminal, MouliBadgeColors.Blue) },
                        title = stringResource(Res.string.ssh_title),
                        tag = "settings.ssh",
                        onClick = onOpenSsh,
                    )
                }
                if (state.paired && state.online && state.link.desktop?.desktopIntegrations == true && onOpenIntegrations != null) {
                    SettingsRowDivider()
                    SettingsNavRow(
                        leading = { SettingsIconBadge(Icons.Filled.Extension, MouliBadgeColors.Teal) },
                        title = stringResource(Res.string.desktop_integrations_title),
                        tag = "settings.integrations",
                        onClick = onOpenIntegrations,
                    )
                }
                SettingsRowDivider()
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Filled.Schedule, MouliBadgeColors.Teal) },
                    title = stringResource(Res.string.drawer_automations),
                    value = state.automations.size.takeIf { it > 0 }?.toString(),
                    onClick = onOpenAutomations,
                )
                SettingsRowDivider()
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Filled.Search, MouliBadgeColors.Sky) },
                    title = stringResource(Res.string.settings_search_chat),
                    onClick = onOpenSearch,
                )
            }

            // Card 5: Behavior Toggles
            SettingsCard {
                SettingsToggleRow(
                    leading = { SettingsIconBadge(Icons.Outlined.EditNote, MouliBadgeColors.Blue) },
                    title = stringResource(Res.string.settings_open_new_chat_launch),
                    checked = openNewChatOnLaunch,
                    onCheckedChange = onOpenNewChatOnLaunch,
                )
                SettingsRowDivider()
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Outlined.RocketLaunch, MouliBadgeColors.Blue) },
                    title = stringResource(Res.string.settings_default_launch_mode),
                    value = launchModeLabel,
                    onClick = {
                        val next = if (defaultLaunchMode == AppMode.Cloud) AppMode.Computer else AppMode.Cloud
                        onDefaultLaunchMode(next)
                    },
                )
                SettingsRowDivider()
                SettingsToggleRow(
                    leading = { SettingsIconBadge(Icons.Outlined.Lightbulb, MouliBadgeColors.Slate) },
                    title = stringResource(Res.string.work_settings_live_thinking),
                    checked = preferences.liveThinking,
                    tag = "settings.liveThinking",
                    onCheckedChange = { on -> onPreferences { it.copy(liveThinking = on) } },
                )
                SettingsRowDivider()
                SettingsToggleRow(
                    leading = { SettingsIconBadge(Icons.Filled.TouchApp, MouliBadgeColors.Slate) },
                    title = stringResource(Res.string.work_settings_haptics),
                    checked = preferences.haptics,
                    tag = "settings.haptics",
                    onCheckedChange = { on -> onPreferences { it.copy(haptics = on) } },
                )
            }

            // Card 6: Legal & Support
            val legalBase = CloudOAuthPkce.normalizeServerUrl(cloudServerUrl)
            Text(
                stringResource(Res.string.settings_legal_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SettingsCard {
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Outlined.Description, MouliBadgeColors.Slate) },
                    title = stringResource(Res.string.settings_legal_user_agreement),
                    onClick = { openBrowser("$legalBase/user-agreement") },
                )
                SettingsRowDivider()
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Outlined.PrivacyTip, MouliBadgeColors.Blue) },
                    title = stringResource(Res.string.settings_legal_privacy_policy),
                    onClick = { openBrowser("$legalBase/privacy-policy") },
                )
                SettingsRowDivider()
                SettingsNavRow(
                    leading = { SettingsIconBadge(Icons.Outlined.Feedback, MouliBadgeColors.Orange) },
                    title = stringResource(Res.string.settings_legal_feedback),
                    onClick = { feedbackOpen = true },
                )
            }

            Spacer(Modifier.size(12.dp))
        }
    }

    if (feedbackOpen) {
        var feedbackDraft by remember { mutableStateOf("") }
        var feedbackBusy by remember { mutableStateOf(false) }
        var feedbackNotice by remember { mutableStateOf<String?>(null) }
        val sentText = stringResource(Res.string.feedback_sent)
        AlertDialog(
            onDismissRequest = { if (!feedbackBusy) feedbackOpen = false },
            title = { Text(stringResource(Res.string.feedback_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = feedbackDraft,
                        onValueChange = { feedbackDraft = it; feedbackNotice = null },
                        placeholder = { Text(stringResource(Res.string.feedback_placeholder)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    feedbackNotice?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.workColors.green)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !feedbackBusy && feedbackDraft.isNotBlank(),
                    onClick = {
                        val text = feedbackDraft.trim()
                        feedbackBusy = true
                        scope.launch {
                            try {
                                onSubmitFeedback(text)
                                feedbackDraft = ""
                                feedbackNotice = sentText
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                feedbackNotice = e.message
                            } finally {
                                feedbackBusy = false
                            }
                        }
                    },
                ) { Text(stringResource(Res.string.feedback_submit)) }
            },
            dismissButton = {
                TextButton(onClick = { feedbackOpen = false }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}

@Composable
internal fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(content = content)
    }
}

@Composable
internal fun SettingsRowDivider() {
    HorizontalDivider(
        color = MaterialTheme.astraviaExtra.border.copy(alpha = 0.7f),
        modifier = Modifier.padding(start = 60.dp, end = 16.dp),
    )
}

@Composable
internal fun SettingsNavRow(
    leading: @Composable () -> Unit,
    title: String,
    value: String? = null,
    showStatusDot: Boolean = false,
    statusDotColor: Color = Color(0xFFEF4444),
    tag: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading()
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showStatusDot) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusDotColor),
            )
        }
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun SettingsToggleRow(
    leading: @Composable () -> Unit,
    title: String,
    checked: Boolean,
    tag: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading()
        Text(
            text = title,
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors =
                SwitchDefaults.colors(
                    checkedTrackColor = if (MaterialTheme.astraviaExtra.isDark) Color(0xFF4B5563) else Color(0xFF0B0C0E),
                    uncheckedTrackColor = if (MaterialTheme.astraviaExtra.isDark) Color(0xFF27272A) else Color(0xFFE5E7EB),
                    checkedThumbColor = Color.White,
                    uncheckedThumbColor = Color.White,
                    uncheckedBorderColor = Color.Transparent,
                    checkedBorderColor = Color.Transparent,
                ),
        )
    }
}

private fun formatRate(rate: Float): String {
    val tenths = kotlin.math.round(rate * 10).toInt()
    return "${tenths / 10}.${tenths % 10}"
}
