package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudOnlineDesktop
import org.astravia.android.domain.remote.link.LinkIndicator
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.cloud_drawer_connect
import org.astravia.android.resources.cloud_drawer_connecting
import org.astravia.android.resources.cloud_settings_computers_header
import org.astravia.android.resources.computer_settings_title
import org.astravia.android.resources.link_live
import org.astravia.android.resources.remote_control
import org.astravia.android.resources.settings_background_link
import org.astravia.android.resources.settings_background_link_denied
import org.astravia.android.resources.settings_background_link_hint
import org.astravia.android.resources.settings_link_computer
import org.astravia.android.resources.unlinked_pill
import org.astravia.android.resources.work_settings_rescan
import org.astravia.android.resources.work_settings_scan
import org.astravia.android.resources.work_settings_unpair
import org.astravia.android.resources.work_settings_unpair_confirm
import org.astravia.android.resources.work_unpaired_description
import org.astravia.android.resources.work_unpaired_title
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.describe
import org.astravia.android.ui.work.linkDetail
import org.astravia.android.ui.work.workColors

@Composable
fun ComputerSettingsScreen(
    state: MirrorState,
    backgroundLink: Boolean,
    onBackgroundLink: (Boolean) -> Unit,
    onPair: () -> Unit,
    onUnpair: () -> Unit,
    onOpenRemote: (() -> Unit)?,
    onlineDesktops: List<CloudOnlineDesktop>,
    pairingDesktopId: String?,
    onConnectOnlineDesktop: (String) -> Unit,
    onBack: () -> Unit,
) {
    var confirmUnpair by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val access =
        rememberNotificationAccess { granted ->
            denied = !granted
            if (granted) onBackgroundLink(true)
        }
    val indicator = LinkIndicator.of(state.link)
    val up = state.paired && indicator == LinkIndicator.Online
    val statusText =
        when {
            state.unlinked != null -> stringResource(Res.string.unlinked_pill)
            up -> stringResource(Res.string.link_live)
            state.paired -> describe(indicator)
            else -> stringResource(Res.string.work_unpaired_title)
        }
    val route = if (up) linkDetail(state.link) else null

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.astraviaExtra.pageBackground)
            .statusBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
            }
            Text(
                stringResource(Res.string.computer_settings_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsCard {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsIconBadge(
                        Icons.Filled.DesktopWindows,
                        if (up) MouliBadgeColors.Green else MouliBadgeColors.Blue,
                        size = 54.dp,
                    )
                    Text(
                        state.desktop?.desktopName?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.settings_link_computer),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        listOfNotNull(statusText, route).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (up) MaterialTheme.workColors.green else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!state.paired) {
                        Text(
                            stringResource(Res.string.work_unpaired_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (state.paired && onOpenRemote != null) {
                            Button(
                                onClick = onOpenRemote,
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(Res.string.remote_control))
                            }
                        }
                        OutlinedButton(
                            onClick = onPair,
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                stringResource(if (state.paired) Res.string.work_settings_rescan else Res.string.work_settings_scan),
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }

            if (onlineDesktops.isNotEmpty()) {
                Text(
                    stringResource(Res.string.cloud_settings_computers_header),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                SettingsCard {
                    onlineDesktops.forEachIndexed { idx, desktop ->
                        if (idx > 0) SettingsRowDivider()
                        val connecting = pairingDesktopId == desktop.deviceId
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SettingsIconBadge(Icons.Filled.DesktopWindows, MouliBadgeColors.Teal)
                            Column(Modifier.weight(1f)) {
                                Text(desktop.deviceName, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                                if (desktop.osLabel.isNotBlank()) {
                                    Text(desktop.osLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (connecting) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(stringResource(Res.string.cloud_drawer_connecting), style = MaterialTheme.typography.labelSmall)
                            } else {
                                TextButton(onClick = { onConnectOnlineDesktop(desktop.deviceId) }) {
                                    Text(stringResource(Res.string.cloud_drawer_connect))
                                }
                            }
                        }
                    }
                }
            }

            SettingsCard {
                SettingsToggleRow(
                    leading = { SettingsIconBadge(Icons.Filled.Notifications, MouliBadgeColors.Violet) },
                    title = stringResource(Res.string.settings_background_link),
                    checked = backgroundLink && access.granted,
                    onCheckedChange = { on -> if (on) access.request() else onBackgroundLink(false) },
                )
                Text(
                    stringResource(if (denied) Res.string.settings_background_link_denied else Res.string.settings_background_link_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 60.dp, end = 16.dp, bottom = 14.dp),
                )
            }

            if (state.paired) {
                SettingsCard {
                    TextButton(
                        onClick = { confirmUnpair = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.workColors.red),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(Res.string.work_settings_unpair), modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
    }

    if (confirmUnpair) {
        AstraviaConfirmDialog(
            title = stringResource(Res.string.work_settings_unpair),
            message = stringResource(Res.string.work_settings_unpair_confirm),
            confirmLabel = stringResource(Res.string.work_settings_unpair),
            onConfirm = {
                confirmUnpair = false
                onUnpair()
            },
            onDismiss = { confirmUnpair = false },
        )
    }
}
