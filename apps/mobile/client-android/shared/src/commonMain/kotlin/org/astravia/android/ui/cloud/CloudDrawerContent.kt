package org.astravia.android.ui.cloud

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.CloudConversationSummary
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.resources.Res
import org.astravia.android.resources.app_name
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.cloud_auth_sign_out
import org.astravia.android.resources.cloud_auth_sign_out_confirm
import org.astravia.android.resources.cloud_chat_delete
import org.astravia.android.resources.cloud_chat_delete_confirm
import org.astravia.android.resources.cloud_chat_empty_history
import org.astravia.android.resources.cloud_chat_no_search_results
import org.astravia.android.resources.cloud_chat_pin
import org.astravia.android.resources.cloud_chat_rename
import org.astravia.android.resources.cloud_chat_rename_title
import org.astravia.android.resources.cloud_chat_search_hint
import org.astravia.android.resources.cloud_chat_title_label
import org.astravia.android.resources.cloud_chat_unpin
import org.astravia.android.resources.cloud_chat_untitled
import org.astravia.android.resources.save
import org.astravia.android.resources.cloud_drawer_computers
import org.astravia.android.resources.cloud_drawer_connect
import org.astravia.android.resources.cloud_drawer_connecting
import org.astravia.android.resources.cloud_drawer_history
import org.astravia.android.resources.cloud_drawer_no_computers
import org.astravia.android.resources.cloud_drawer_pair_qr
import org.astravia.android.resources.cloud_drawer_quota_remaining
import org.astravia.android.resources.cloud_drawer_refresh
import org.astravia.android.resources.cloud_drawer_sessions_running
import org.astravia.android.resources.cloud_drawer_settings
import org.astravia.android.resources.cloud_mode_cloud
import org.astravia.android.resources.cloud_mode_computer
import org.astravia.android.resources.cloud_new_chat
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.GlassCircleButton
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.shell.LocalHomeBeside
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

@Composable
fun CloudDrawerContent(
    state: CloudState,
    currentMode: AppMode,
    onModeChange: (AppMode) -> Unit,
    onNewChat: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onRenameConversation: (String, String) -> Unit = { _, _ -> },
    onPinConversation: (String, Boolean) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onConnectOnlineDesktop: (String) -> Unit,
    onOpenQrPairing: () -> Unit,
    onRefreshDesktops: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onSignOut: () -> Unit,
    onClose: () -> Unit,
) {
    var deleting by remember { mutableStateOf<CloudConversationSummary?>(null) }
    var renaming by remember { mutableStateOf<CloudConversationSummary?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var confirmSignOut by remember { mutableStateOf(false) }

    val filteredConversations =
        remember(state.conversations, searchQuery) {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) {
                state.conversations
            } else {
                state.conversations.filter {
                    it.title.lowercase().contains(q) || it.lastMessagePreview.lowercase().contains(q)
                }
            }
        }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.astraviaExtra.pageBackground)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(Res.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (!LocalHomeBeside.current) {
                GlassCircleButton(Icons.Filled.Close, stringResource(Res.string.close), onClick = onClose, size = 40.dp)
            }
        }

        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Picker(
                listOf(
                    Segment(
                        label = stringResource(Res.string.cloud_mode_cloud),
                        selected = currentMode == AppMode.Cloud,
                        tag = "mode.cloud",
                        onSelect = { onModeChange(AppMode.Cloud) },
                    ),
                    Segment(
                        label = stringResource(Res.string.cloud_mode_computer),
                        selected = currentMode == AppMode.Computer,
                        tag = "mode.computer",
                        onSelect = { onModeChange(AppMode.Computer) },
                    ),
                ),
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.workColors.card2,
                modifier = Modifier.fillMaxWidth().clickable { onNewChat() },
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(stringResource(Res.string.cloud_new_chat), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                }
            }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(Res.string.cloud_chat_search_hint), style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close), modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                Text(
                    stringResource(Res.string.cloud_drawer_history),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                )
            }
            if (filteredConversations.isEmpty()) {
                item {
                    Text(
                        stringResource(if (searchQuery.isBlank()) Res.string.cloud_chat_empty_history else Res.string.cloud_chat_no_search_results),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                }
            } else {
                items(filteredConversations, key = { it.id }) { conv ->
                    val selected = conv.id == state.activeConversationId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.workColors.card2 else MaterialTheme.astraviaExtra.pageBackground,
                        modifier = Modifier.fillMaxWidth().clickable { onSelectConversation(conv.id) },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    conv.title.ifBlank { stringResource(Res.string.cloud_chat_untitled) },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (conv.lastMessagePreview.isNotBlank()) {
                                    Text(
                                        conv.lastMessagePreview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { renaming = conv },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = stringResource(Res.string.cloud_chat_rename),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            IconButton(
                                onClick = { onPinConversation(conv.id, !conv.pinned) },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    Icons.Filled.PushPin,
                                    contentDescription = stringResource(if (conv.pinned) Res.string.cloud_chat_unpin else Res.string.cloud_chat_pin),
                                    tint = if (conv.pinned) MaterialTheme.workColors.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            IconButton(
                                onClick = { deleting = conv },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(Res.string.cloud_chat_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.astraviaExtra.border)
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(Res.string.cloud_drawer_computers),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onRefreshDesktops, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(Res.string.cloud_drawer_refresh),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    TextButton(onClick = onOpenQrPairing, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(Res.string.cloud_drawer_pair_qr), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (state.onlineDesktops.isEmpty()) {
                item {
                    Text(
                        stringResource(Res.string.cloud_drawer_no_computers),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            } else {
                items(state.onlineDesktops, key = { it.deviceId }) { desktop ->
                    val connecting = state.pairingDesktopId == desktop.deviceId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.workColors.card2,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Outlined.DesktopWindows, contentDescription = null, modifier = Modifier.size(18.dp))
                            Column(Modifier.weight(1f)) {
                                Text(desktop.deviceName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub =
                                    if (connecting) {
                                        stringResource(Res.string.cloud_drawer_connecting)
                                    } else {
                                        listOfNotNull(
                                            desktop.osLabel.takeIf { it.isNotBlank() },
                                            desktop.runningSessions.takeIf { it > 0 }?.let { stringResource(Res.string.cloud_drawer_sessions_running, it) },
                                        ).joinToString(" · ")
                                    }
                                if (sub.isNotBlank()) {
                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (connecting) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                TextButton(onClick = { onConnectOnlineDesktop(desktop.deviceId) }) {
                                    Text(stringResource(Res.string.cloud_drawer_connect))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Account footer
        HorizontalDivider(color = MaterialTheme.astraviaExtra.border)
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenSettings)
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    state.user?.displayName.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val quotaText =
                    state.subscription?.let { sub ->
                        val win = sub.windows.firstOrNull()
                        if (win != null && win.limit > 0) {
                            "${sub.tierName} · ${stringResource(Res.string.cloud_drawer_quota_remaining, sub.currency.formatQuota(win.remaining))}"
                        } else {
                            sub.tierName
                        }
                    }.orEmpty()
                if (quotaText.isNotBlank()) {
                    Text(
                        quotaText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(Res.string.cloud_drawer_settings))
            }
            IconButton(onClick = { confirmSignOut = true }) {
                Icon(Icons.Outlined.Logout, contentDescription = stringResource(Res.string.cloud_auth_sign_out))
            }
        }
    }

    renaming?.let { target ->
        var draftTitle by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(Res.string.cloud_chat_rename_title)) },
            text = {
                OutlinedTextField(
                    value = draftTitle,
                    onValueChange = { draftTitle = it },
                    label = { Text(stringResource(Res.string.cloud_chat_title_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = draftTitle.isNotBlank(),
                    onClick = {
                        onRenameConversation(target.id, draftTitle.trim())
                        renaming = null
                    },
                ) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
    deleting?.let { target ->
        AstraviaConfirmDialog(
            title = stringResource(Res.string.cloud_chat_delete),
            message = stringResource(Res.string.cloud_chat_delete_confirm),
            confirmLabel = stringResource(Res.string.cloud_chat_delete),
            onConfirm = {
                onDeleteConversation(target.id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
    if (confirmSignOut) {
        AstraviaConfirmDialog(
            title = stringResource(Res.string.cloud_auth_sign_out),
            message = stringResource(Res.string.cloud_auth_sign_out_confirm),
            confirmLabel = stringResource(Res.string.cloud_auth_sign_out),
            onConfirm = {
                onSignOut()
                confirmSignOut = false
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}
