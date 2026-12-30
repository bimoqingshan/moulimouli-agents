package org.astravia.android.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudRedeemResult
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.CloudUsagePoint
import org.astravia.android.resources.Res
import org.astravia.android.resources.account_delete_action
import org.astravia.android.resources.account_delete_confirm
import org.astravia.android.resources.account_delete_message
import org.astravia.android.resources.account_delete_password_hint
import org.astravia.android.resources.account_delete_title
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_account_announcements_header
import org.astravia.android.resources.cloud_account_change_password
import org.astravia.android.resources.cloud_account_confirm_password
import org.astravia.android.resources.cloud_account_edit_nickname
import org.astravia.android.resources.cloud_account_email
import org.astravia.android.resources.cloud_account_expires_at
import org.astravia.android.resources.cloud_account_new_password
import org.astravia.android.resources.cloud_account_nickname
import org.astravia.android.resources.cloud_account_nickname_saved
import org.astravia.android.resources.cloud_account_no_announcements
import org.astravia.android.resources.cloud_account_no_subscription
import org.astravia.android.resources.cloud_account_old_password
import org.astravia.android.resources.cloud_account_open_wallet
import org.astravia.android.resources.cloud_account_password_mismatch
import org.astravia.android.resources.cloud_account_password_updated
import org.astravia.android.resources.cloud_account_profile_header
import org.astravia.android.resources.cloud_account_quota_used
import org.astravia.android.resources.cloud_account_redeem_action
import org.astravia.android.resources.cloud_account_redeem_header
import org.astravia.android.resources.cloud_account_redeem_hint
import org.astravia.android.resources.cloud_account_redeem_success
import org.astravia.android.resources.cloud_account_reset_at
import org.astravia.android.resources.cloud_account_security_header
import org.astravia.android.resources.cloud_account_subscription_header
import org.astravia.android.resources.cloud_account_usage_30d
import org.astravia.android.resources.cloud_account_usage_7d
import org.astravia.android.resources.cloud_account_usage_credits
import org.astravia.android.resources.cloud_account_usage_empty
import org.astravia.android.resources.cloud_account_usage_header
import org.astravia.android.resources.cloud_account_usage_requests
import org.astravia.android.resources.cloud_account_usage_tokens
import org.astravia.android.resources.cloud_account_username
import org.astravia.android.resources.cloud_account_wallet_failed
import org.astravia.android.resources.cloud_auth_password_short
import org.astravia.android.resources.cloud_auth_sign_out
import org.astravia.android.resources.cloud_auth_sign_out_confirm
import org.astravia.android.resources.cloud_drawer_quota_remaining
import org.astravia.android.resources.cloud_settings_account_title
import org.astravia.android.resources.save
import org.astravia.android.ui.cloud.rememberExternalBrowserLauncher
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.GlassCapsuleButton
import org.astravia.android.ui.design.GlassCircleButton
import org.astravia.android.ui.design.form.ButtonRole
import org.astravia.android.ui.design.form.FormMetrics
import org.astravia.android.ui.design.form.Section
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.design.form.button
import org.astravia.android.ui.design.form.custom
import org.astravia.android.ui.design.form.labeledContent
import org.astravia.android.ui.design.form.picker
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

@Composable
fun AccountSettingsScreen(
    state: CloudState,
    onBack: () -> Unit,
    onUpdateNickname: suspend (String) -> Unit,
    onChangePassword: suspend (String, String) -> Unit,
    onRedeemCode: suspend (String) -> CloudRedeemResult,
    onCreateWebHandoffUrl: suspend (String) -> String,
    onRefreshUsage: (Int) -> Unit,
    onRefreshAnnouncements: () -> Unit,
    onMarkAnnouncementRead: (String) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: suspend (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val openBrowser = rememberExternalBrowserLauncher()
    var redeemInput by remember { mutableStateOf("") }
    var redeemBusy by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var editNicknameOpen by remember { mutableStateOf(false) }
    var changePasswordOpen by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var deleteAccountOpen by remember { mutableStateOf(false) }
    var expandedAnnouncementId by remember { mutableStateOf<String?>(null) }

    val walletFailedText = stringResource(Res.string.cloud_account_wallet_failed)
    val nicknameSavedText = stringResource(Res.string.cloud_account_nickname_saved)
    val passwordUpdatedText = stringResource(Res.string.cloud_account_password_updated)
    val redeemSuccessTemplate = stringResource(Res.string.cloud_account_redeem_success, "%s")

    LaunchedEffect(state.authenticated) {
        if (state.authenticated) {
            onRefreshUsage(state.usageDays)
            onRefreshAnnouncements()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.astraviaExtra.pageBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            GlassCircleButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.back), onClick = onBack, size = 44.dp, tag = "account.back")
        }
        Text(
            stringResource(Res.string.cloud_settings_account_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() },
        )

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(FormMetrics.SectionGap)) {
            statusNotice?.takeIf { it.isNotBlank() }?.let { msg ->
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.workColors.card2, modifier = Modifier.fillMaxWidth()) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.workColors.green, modifier = Modifier.padding(12.dp))
                }
            }
            statusError?.takeIf { it.isNotBlank() }?.let { msg ->
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.workColors.card2, modifier = Modifier.fillMaxWidth()) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.workColors.red, modifier = Modifier.padding(12.dp))
                }
            }

            // Profile
            Section(header = stringResource(Res.string.cloud_account_profile_header)) {
                labeledContent(stringResource(Res.string.cloud_account_nickname), state.user?.displayName.orEmpty())
                labeledContent(stringResource(Res.string.cloud_account_username), state.user?.username.orEmpty())
                if (!state.user?.email.isNullOrBlank()) {
                    labeledContent(stringResource(Res.string.cloud_account_email), state.user?.email.orEmpty())
                }
                button(
                    stringResource(Res.string.cloud_account_edit_nickname),
                    icon = Icons.Outlined.Edit,
                    onClick = { editNicknameOpen = true },
                    role = ButtonRole.Disclosure,
                )
            }

            // Subscription & Quota
            Section(header = stringResource(Res.string.cloud_account_subscription_header)) {
                custom {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val sub = state.subscription
                        if (sub == null || (!sub.active && sub.windows.isEmpty())) {
                            Text(
                                stringResource(Res.string.cloud_account_no_subscription),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    sub.tierName.ifBlank { sub.badgeText },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (sub.badgeText.isNotBlank()) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.workColors.card2) {
                                        Text(
                                            sub.badgeText,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            sub.windows.firstOrNull()?.let { win ->
                                val progress = if (win.limit > 0) (win.consumed.toFloat() / win.limit.toFloat()).coerceIn(0f, 1f) else 0f
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        stringResource(
                                            Res.string.cloud_account_quota_used,
                                            sub.currency.formatQuota(win.consumed),
                                            sub.currency.formatQuota(win.limit),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        stringResource(Res.string.cloud_drawer_quota_remaining, sub.currency.formatQuota(win.remaining)),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                if (sub.tierId != "wallet" && win.resetAt.isNotBlank()) {
                                    Text(
                                        stringResource(Res.string.cloud_account_reset_at, win.resetAt.take(10)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            sub.expiresAt?.takeIf { it.isNotBlank() }?.let { exp ->
                                Text(
                                    stringResource(Res.string.cloud_account_expires_at, exp.take(10)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                button(
                    stringResource(Res.string.cloud_account_open_wallet),
                    icon = Icons.Outlined.AccountBalanceWallet,
                    role = ButtonRole.Disclosure,
                    onClick = {
                        statusError = null
                        scope.launch {
                            try {
                                val url = onCreateWebHandoffUrl("/wallet")
                                if (!openBrowser(url)) {
                                    statusError = walletFailedText
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                statusError = e.message ?: walletFailedText
                            }
                        }
                    },
                )
            }

            // Redeem Code
            Section(header = stringResource(Res.string.cloud_account_redeem_header)) {
                custom {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = redeemInput,
                            onValueChange = {
                                redeemInput = it
                                statusError = null
                            },
                            placeholder = { Text(stringResource(Res.string.cloud_account_redeem_hint)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        if (redeemBusy) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            GlassCapsuleButton(
                                text = stringResource(Res.string.cloud_account_redeem_action),
                                prominent = true,
                                enabled = redeemInput.isNotBlank(),
                                onClick = {
                                    val code = redeemInput.trim()
                                    if (code.isEmpty()) return@GlassCapsuleButton
                                    redeemBusy = true
                                    statusError = null
                                    statusNotice = null
                                    scope.launch {
                                        try {
                                            val granted = onRedeemCode(code)
                                            redeemInput = ""
                                            statusNotice = redeemSuccessTemplate.replace("%s", granted.currency.formatQuota(granted.quotaTokens))
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Throwable) {
                                            statusError = e.message
                                        } finally {
                                            redeemBusy = false
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // Usage Stats
            Section(header = stringResource(Res.string.cloud_account_usage_header)) {
                picker(
                    listOf(
                        Segment(
                            label = stringResource(Res.string.cloud_account_usage_7d),
                            selected = state.usageDays == 7,
                            tag = "account.usage.7d",
                            onSelect = { onRefreshUsage(7) },
                        ),
                        Segment(
                            label = stringResource(Res.string.cloud_account_usage_30d),
                            selected = state.usageDays == 30,
                            tag = "account.usage.30d",
                            onSelect = { onRefreshUsage(30) },
                        ),
                    ),
                )
                custom {
                    val series = state.usageSeries
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (state.loadingUsage && series == null) {
                            Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        } else if (series == null || series.points.isEmpty()) {
                            Text(
                                stringResource(Res.string.cloud_account_usage_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                UsageMetric(stringResource(Res.string.cloud_account_usage_requests), series.totalRequests.toString())
                                UsageMetric(stringResource(Res.string.cloud_account_usage_tokens), formatCompact(series.totalTokens))
                                UsageMetric(stringResource(Res.string.cloud_account_usage_credits), series.currency.formatUsdCost(series.totalCredits))
                            }
                            UsageBarChart(series.points)
                        }
                    }
                }
            }

            // Security
            Section(header = stringResource(Res.string.cloud_account_security_header)) {
                button(
                    stringResource(Res.string.cloud_account_change_password),
                    icon = Icons.Outlined.Lock,
                    role = ButtonRole.Disclosure,
                    onClick = { changePasswordOpen = true },
                )
            }

            // Announcements
            Section(header = stringResource(Res.string.cloud_account_announcements_header)) {
                if (state.announcements.isEmpty()) {
                    custom {
                        Text(
                            stringResource(Res.string.cloud_account_no_announcements),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    custom {
                        Column(Modifier.fillMaxWidth()) {
                            state.announcements.forEach { item ->
                                val expanded = expandedAnnouncementId == item.id
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            expandedAnnouncementId = if (expanded) null else item.id
                                            if (!item.read) onMarkAnnouncementRead(item.id)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Outlined.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Text(
                                            item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (item.createdAt.isNotBlank()) {
                                            Text(
                                                item.createdAt.take(10),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    AnimatedVisibility(expanded) {
                                        Text(
                                            item.content,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Section {
                button(
                    stringResource(Res.string.cloud_auth_sign_out),
                    role = ButtonRole.Destructive,
                    onClick = { confirmSignOut = true },
                )
            }

            Section {
                button(
                    stringResource(Res.string.account_delete_action),
                    role = ButtonRole.Destructive,
                    onClick = { deleteAccountOpen = true },
                )
            }
        }
    }

    if (deleteAccountOpen) {
        var deletePassword by remember { mutableStateOf("") }
        var deleteBusy by remember { mutableStateOf(false) }
        var deleteError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!deleteBusy) deleteAccountOpen = false },
            title = { Text(stringResource(Res.string.account_delete_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(Res.string.account_delete_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = deletePassword,
                        onValueChange = { deletePassword = it; deleteError = null },
                        label = { Text(stringResource(Res.string.account_delete_password_hint)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    deleteError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.workColors.red)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deleteBusy,
                    onClick = {
                        deleteBusy = true
                        scope.launch {
                            try {
                                onDeleteAccount(deletePassword)
                                deleteAccountOpen = false
                                onBack()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                deleteError = e.message
                            } finally {
                                deleteBusy = false
                            }
                        }
                    },
                ) {
                    Text(
                        stringResource(Res.string.account_delete_confirm),
                        color = MaterialTheme.workColors.red,
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !deleteBusy, onClick = { deleteAccountOpen = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    if (editNicknameOpen) {
        var value by remember { mutableStateOf(state.user?.displayName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editNicknameOpen = false },
            title = { Text(stringResource(Res.string.cloud_account_edit_nickname)) },
            text = {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(stringResource(Res.string.cloud_account_nickname)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = value.isNotBlank(),
                    onClick = {
                        val next = value.trim()
                        editNicknameOpen = false
                        scope.launch {
                            try {
                                onUpdateNickname(next)
                                statusError = null
                                statusNotice = nicknameSavedText
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                statusError = e.message
                            }
                        }
                    },
                ) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { editNicknameOpen = false }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }

    if (changePasswordOpen) {
        ChangePasswordDialog(
            onSubmit = { oldPwd, newPwd ->
                onChangePassword(oldPwd, newPwd)
                statusError = null
                statusNotice = passwordUpdatedText
                changePasswordOpen = false
            },
            onDismiss = { changePasswordOpen = false },
        )
    }

    if (confirmSignOut) {
        AstraviaConfirmDialog(
            title = stringResource(Res.string.cloud_auth_sign_out),
            message = stringResource(Res.string.cloud_auth_sign_out_confirm),
            confirmLabel = stringResource(Res.string.cloud_auth_sign_out),
            onConfirm = {
                confirmSignOut = false
                onSignOut()
                onBack()
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}

@Composable
private fun UsageMetric(label: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun UsageBarChart(points: List<CloudUsagePoint>) {
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.workColors.card2
    val maxVal = max(1.0, points.maxOfOrNull { if (it.tokens > 0) it.tokens.toDouble() else it.credits } ?: 1.0)
    Canvas(Modifier.fillMaxWidth().height(72.dp)) {
        val count = points.size
        if (count == 0) return@Canvas
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.dp.toPx())
        points.forEachIndexed { idx, p ->
            val v = if (p.tokens > 0) p.tokens.toDouble() else p.credits
            val frac = (v / maxVal).toFloat().coerceIn(0.05f, 1f)
            val x = idx * (barWidth + gap)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(x, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
            val h = size.height * frac
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
        }
    }
}

@Composable
private fun ChangePasswordDialog(
    onSubmit: suspend (oldPassword: String, newPassword: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var oldPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirmPwd by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val shortErr = stringResource(Res.string.cloud_auth_password_short)
    val mismatchErr = stringResource(Res.string.cloud_account_password_mismatch)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.cloud_account_change_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = oldPwd,
                    onValueChange = { oldPwd = it; error = null },
                    label = { Text(stringResource(Res.string.cloud_account_old_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = newPwd,
                    onValueChange = { newPwd = it; error = null },
                    label = { Text(stringResource(Res.string.cloud_account_new_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = confirmPwd,
                    onValueChange = { confirmPwd = it; error = null },
                    label = { Text(stringResource(Res.string.cloud_account_confirm_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.workColors.red)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && oldPwd.isNotEmpty() && newPwd.isNotEmpty(),
                onClick = {
                    when {
                        newPwd.length < 8 -> error = shortErr
                        newPwd != confirmPwd -> error = mismatchErr
                        else -> {
                            busy = true
                            scope.launch {
                                try {
                                    onSubmit(oldPwd, newPwd)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    error = e.message
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                },
            ) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

private fun formatCompact(n: Long): String =
    when {
        n >= 1_000_000 -> "${((n / 100_000.0).roundToLong() / 10.0)}M"
        n >= 1_000 -> "${((n / 100.0).roundToLong() / 10.0)}K"
        else -> n.toString()
    }

private fun formatCredits(value: Double): String {
    val scaled = (value * 100.0).roundToLong()
    val whole = scaled / 100
    val frac = kotlin.math.abs(scaled % 100).toString().padStart(2, '0')
    return "$whole.$frac"
}
