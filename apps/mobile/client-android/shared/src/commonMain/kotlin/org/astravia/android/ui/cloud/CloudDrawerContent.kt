package org.astravia.android.ui.cloud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.CloudConversationSummary
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.app_name
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_chat_delete
import org.astravia.android.resources.cloud_chat_delete_confirm
import org.astravia.android.resources.cloud_chat_empty_history
import org.astravia.android.resources.cloud_chat_pin
import org.astravia.android.resources.cloud_chat_rename
import org.astravia.android.resources.cloud_chat_rename_title
import org.astravia.android.resources.cloud_chat_title_label
import org.astravia.android.resources.cloud_chat_unpin
import org.astravia.android.resources.cloud_chat_untitled
import org.astravia.android.resources.cloud_drawer_computers
import org.astravia.android.resources.cloud_drawer_connect
import org.astravia.android.resources.cloud_drawer_connecting
import org.astravia.android.resources.cloud_drawer_settings
import org.astravia.android.resources.drawer_abilities
import org.astravia.android.resources.drawer_announcements
import org.astravia.android.resources.drawer_automations
import org.astravia.android.resources.drawer_computer_workspace
import org.astravia.android.resources.drawer_filter_all
import org.astravia.android.resources.drawer_filter_cloud
import org.astravia.android.resources.drawer_filter_computer
import org.astravia.android.resources.drawer_less
import org.astravia.android.resources.drawer_main_chat
import org.astravia.android.resources.drawer_memory
import org.astravia.android.resources.drawer_more
import org.astravia.android.resources.drawer_new_chat
import org.astravia.android.resources.drawer_recent
import org.astravia.android.resources.drawer_remote_desktop
import org.astravia.android.resources.drawer_sign_in
import org.astravia.android.resources.drawer_task_board
import org.astravia.android.resources.save
import org.astravia.android.resources.search_title
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.MouliBrandAvatar
import org.astravia.android.ui.design.MouliMascotMark
import org.astravia.android.ui.design.UserAvatarCircle
import org.astravia.android.ui.design.withUniqueKeys
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

private enum class RecentFilter { All, Cloud, Computer }

private sealed interface UnifiedRecentItem {
    val key: String
    val title: String
    val pinned: Boolean
    val updatedAt: Long

    data class Cloud(val conv: CloudConversationSummary) : UnifiedRecentItem {
        override val key: String = "c:${conv.id}"
        override val title: String = conv.title
        override val pinned: Boolean = conv.pinned
        override val updatedAt: Long = conv.updatedAt
    }

    data class Desktop(val session: RemoteSessionSummary) : UnifiedRecentItem {
        override val key: String = "d:${session.id}"
        override val title: String = session.title.ifBlank { session.preview.orEmpty() }
        override val pinned: Boolean = session.pinned
        override val updatedAt: Long = session.updatedAt
    }
}

/**
 * Unified clean drawer fusing Cloud chats and paired Desktop workspace navigation,
 * modeled after the minimalist layered sidebar layout.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    onSignOut: () -> Unit = {},
    onClose: () -> Unit = {},
    workState: MirrorState? = null,
    onMainChat: () -> Unit = {
        onModeChange(AppMode.Cloud)
        onClose()
    },
    onOpenComputerWorkspace: () -> Unit = { onModeChange(AppMode.Computer) },
    onOpenDesktopSession: (String) -> Unit = {},
    onOpenAutomations: () -> Unit = {},
    onOpenAbilities: () -> Unit = {},
    onOpenMemory: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenBoard: () -> Unit = {},
    onOpenRemote: (() -> Unit)? = null,
    onOpenAccountOrSignIn: () -> Unit = onOpenSettings,
    onOpenAnnouncements: () -> Unit = onOpenAccountOrSignIn,
) {
    var deleting by remember { mutableStateOf<CloudConversationSummary?>(null) }
    var renaming by remember { mutableStateOf<CloudConversationSummary?>(null) }
    var moreExpanded by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(RecentFilter.All) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var menuForId by remember { mutableStateOf<String?>(null) }

    val unreadAnnouncements = state.announcements.count { !it.read }
    val desktopOnline = workState?.paired == true && workState.online
    val recentItems =
        remember(state.conversations, workState?.sessions, filter) {
            val cloudList =
                if (filter == RecentFilter.Computer) {
                    emptyList()
                } else {
                    state.conversations.map { UnifiedRecentItem.Cloud(it) }
                }
            val desktopList =
                if (filter == RecentFilter.Cloud) {
                    emptyList()
                } else {
                    workState?.sessions.orEmpty().map { UnifiedRecentItem.Desktop(it) }
                }
            (cloudList + desktopList).sortedWith(
                compareByDescending<UnifiedRecentItem> { it.pinned }
                    .thenByDescending { it.updatedAt },
            )
        }

    val extra = MaterialTheme.astraviaExtra
    val selectedBg = if (extra.isDark) MaterialTheme.workColors.card2 else Color(0xFFF3F4F6)

    Column(
        Modifier
            .fillMaxSize()
            .background(extra.canvasBackground)
            .statusBarsPadding(),
    ) {
        // Minimal top header: Mascot mark + Brand + online dot + search button
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MouliMascotMark(size = 24.dp)
            Spacer(Modifier.size(8.dp))
            Text(
                text = stringResource(Res.string.app_name),
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (desktopOnline) {
                Box(
                    Modifier
                        .padding(start = 8.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.workColors.green),
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenSearch) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = stringResource(Res.string.search_title),
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        // Scrollable nav + minimal recent history
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "nav.main") {
                DrawerNavRow(
                    selected = currentMode == AppMode.Cloud,
                    selectedBg = selectedBg,
                    leading = { MouliBrandAvatar(size = 24.dp, showBackdrop = true) },
                    label = stringResource(Res.string.drawer_main_chat),
                    onClick = onMainChat,
                )
            }
            item(key = "nav.newChat") {
                DrawerNavRow(
                    selected = false,
                    selectedBg = selectedBg,
                    leading = { Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(21.dp)) },
                    label = stringResource(Res.string.drawer_new_chat),
                    onClick = onNewChat,
                )
            }
            item(key = "nav.computer") {
                DrawerNavRow(
                    selected = currentMode == AppMode.Computer,
                    selectedBg = selectedBg,
                    leading = { Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    label = stringResource(Res.string.drawer_computer_workspace),
                    trailing =
                        workState?.desktop?.desktopName?.takeIf { workState.paired && it.isNotBlank() }?.let { name ->
                            {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (desktopOnline) MaterialTheme.workColors.green else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                    onClick = onOpenComputerWorkspace,
                )
            }
            item(key = "nav.automations") {
                DrawerNavRow(
                    selected = false,
                    selectedBg = selectedBg,
                    leading = { Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(21.dp)) },
                    label = stringResource(Res.string.drawer_automations),
                    onClick = onOpenAutomations,
                )
            }
            item(key = "nav.abilities") {
                DrawerNavRow(
                    selected = false,
                    selectedBg = selectedBg,
                    leading = { Icon(Icons.Outlined.Layers, contentDescription = null, modifier = Modifier.size(21.dp)) },
                    label = stringResource(Res.string.drawer_abilities),
                    onClick = onOpenAbilities,
                )
            }
            item(key = "nav.memory") {
                DrawerNavRow(
                    selected = false,
                    selectedBg = selectedBg,
                    leading = { Icon(Icons.Outlined.Psychology, contentDescription = null, modifier = Modifier.size(21.dp)) },
                    label = stringResource(Res.string.drawer_memory),
                    onClick = onOpenMemory,
                )
            }
            item(key = "nav.more") {
                DrawerNavRow(
                    selected = false,
                    selectedBg = selectedBg,
                    leading = {
                        Icon(
                            if (moreExpanded) Icons.Outlined.ExpandLess else Icons.Filled.MoreHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(21.dp),
                        )
                    },
                    label = stringResource(if (moreExpanded) Res.string.drawer_less else Res.string.drawer_more),
                    onClick = { moreExpanded = !moreExpanded },
                )
            }
            item(key = "nav.moreContent") {
                AnimatedVisibility(moreExpanded) {
                    Column(
                        Modifier.padding(start = 12.dp, top = 2.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (workState?.paired == true) {
                            DrawerSubRow(Icons.Outlined.Dashboard, stringResource(Res.string.drawer_task_board), onOpenBoard)
                        }
                        if (onOpenRemote != null) {
                            DrawerSubRow(Icons.Outlined.DesktopWindows, stringResource(Res.string.drawer_remote_desktop), onOpenRemote)
                        }
                        if (state.onlineDesktops.isNotEmpty()) {
                            Text(
                                stringResource(Res.string.cloud_drawer_computers),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp),
                            )
                            state.onlineDesktops.forEach { desktop ->
                                val connecting = state.pairingDesktopId == desktop.deviceId
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.DesktopWindows, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Text(
                                        desktop.deviceName,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (connecting) {
                                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text(
                                            stringResource(Res.string.cloud_drawer_connect),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = extra.accentBlue,
                                            modifier = Modifier.clickable { onConnectOnlineDesktop(desktop.deviceId) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "recent.divider") {
                HorizontalDivider(
                    color = extra.border,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
            item(key = "recent.header") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(Res.string.drawer_recent),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        IconButton(onClick = { filterMenuOpen = true }, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Filled.MoreHoriz,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(expanded = filterMenuOpen, onDismissRequest = { filterMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.drawer_filter_all)) },
                                onClick = { filter = RecentFilter.All; filterMenuOpen = false },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.drawer_filter_cloud)) },
                                onClick = { filter = RecentFilter.Cloud; filterMenuOpen = false },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.drawer_filter_computer)) },
                                onClick = { filter = RecentFilter.Computer; filterMenuOpen = false },
                            )
                        }
                    }
                }
            }

            if (recentItems.isEmpty()) {
                item(key = "recent.empty") {
                    Text(
                        stringResource(Res.string.cloud_chat_empty_history),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    )
                }
            } else {
                val keyedRecent = recentItems.withUniqueKeys { it.key }
                items(keyedRecent, key = { it.first }) { (_, item) ->
                    val isSelected =
                        when (item) {
                            is UnifiedRecentItem.Cloud -> currentMode == AppMode.Cloud && item.conv.id == state.activeConversationId
                            is UnifiedRecentItem.Desktop -> false
                        }
                    Box(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) selectedBg else Color.Transparent)
                                .combinedClickable(
                                    onClick = {
                                        when (item) {
                                            is UnifiedRecentItem.Cloud -> {
                                                onModeChange(AppMode.Cloud)
                                                onSelectConversation(item.conv.id)
                                            }
                                            is UnifiedRecentItem.Desktop -> onOpenDesktopSession(item.session.id)
                                        }
                                    },
                                    onLongClick = {
                                        if (item is UnifiedRecentItem.Cloud) {
                                            menuForId = item.conv.id
                                        }
                                    },
                                )
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (item.pinned) {
                                Icon(
                                    Icons.Filled.PushPin,
                                    contentDescription = null,
                                    tint = extra.accentBlue,
                                    modifier = Modifier.size(13.dp),
                                )
                            } else if (item is UnifiedRecentItem.Desktop) {
                                Icon(
                                    Icons.Outlined.DesktopWindows,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Text(
                                text = item.title.ifBlank { stringResource(Res.string.cloud_chat_untitled) },
                                fontSize = 15.5.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (item is UnifiedRecentItem.Cloud && menuForId == item.conv.id) {
                            DropdownMenu(
                                expanded = true,
                                onDismissRequest = { menuForId = null },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.cloud_chat_rename)) },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                    onClick = {
                                        menuForId = null
                                        renaming = item.conv
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (item.conv.pinned) Res.string.cloud_chat_unpin else Res.string.cloud_chat_pin)) },
                                    leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                                    onClick = {
                                        menuForId = null
                                        onPinConversation(item.conv.id, !item.conv.pinned)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.cloud_chat_delete), color = MaterialTheme.workColors.red) },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.workColors.red) },
                                    onClick = {
                                        menuForId = null
                                        deleting = item.conv
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Fixed bottom account bar: Avatar + Username >  |  Scan  Bell(dot)  Settings
        HorizontalDivider(color = extra.border)
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenAccountOrSignIn)
                    .padding(vertical = 4.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val displayName = state.user?.displayName.takeIf { state.authenticated && !it.isNullOrBlank() }
                UserAvatarCircle(name = displayName.orEmpty(), size = 34.dp)
                Text(
                    text = displayName ?: stringResource(Res.string.drawer_sign_in),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(onClick = onOpenQrPairing, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(21.dp))
            }
            Box {
                IconButton(onClick = onOpenAnnouncements, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Outlined.Notifications,
                        contentDescription = stringResource(Res.string.drawer_announcements),
                        modifier = Modifier.size(21.dp),
                    )
                }
                if (unreadAnnouncements > 0) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = (-8).dp, y = 8.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.workColors.red),
                    )
                }
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = stringResource(Res.string.cloud_drawer_settings),
                    modifier = Modifier.size(21.dp),
                )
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
}

@Composable
private fun DrawerNavRow(
    selected: Boolean,
    selectedBg: Color,
    leading: @Composable () -> Unit,
    label: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) selectedBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            leading()
        }
        Text(
            text = label,
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
private fun DrawerSubRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
    }
}
