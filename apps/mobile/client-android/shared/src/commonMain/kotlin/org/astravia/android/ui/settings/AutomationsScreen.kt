package org.astravia.android.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.automations_create_action
import org.astravia.android.resources.automations_delete_confirm
import org.astravia.android.resources.automations_empty
import org.astravia.android.resources.automations_empty_hint
import org.astravia.android.resources.automations_interval_label
import org.astravia.android.resources.automations_name_label
import org.astravia.android.resources.automations_new
import org.astravia.android.resources.automations_not_connected
import org.astravia.android.resources.automations_prompt_label
import org.astravia.android.resources.automations_run_now
import org.astravia.android.resources.automations_running
import org.astravia.android.resources.automations_schedule_daily
import org.astravia.android.resources.automations_schedule_interval
import org.astravia.android.resources.automations_schedule_label
import org.astravia.android.resources.automations_schedule_weekly
import org.astravia.android.resources.automations_time_label
import org.astravia.android.resources.automations_title
import org.astravia.android.resources.automations_unsupported_desktop
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_drawer_pair_qr
import org.astravia.android.resources.delete
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.design.withUniqueKeys
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

@Composable
fun AutomationsScreen(
    state: MirrorState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onRunNow: (String) -> Unit,
    onCreate: (RemoteAutomationCreateRequest, (Boolean) -> Unit) -> Unit,
    onDelete: (String) -> Unit,
    onPair: () -> Unit,
) {
    val supported = state.link.desktop?.automations == true
    val canManage = state.paired && state.online && supported
    var createOpen by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<RemoteAutomationTask?>(null) }

    LaunchedEffect(canManage) {
        if (canManage) onRefresh()
    }

    Scaffold(
        containerColor = MaterialTheme.astraviaExtra.pageBackground,
        floatingActionButton = {
            if (canManage) {
                FloatingActionButton(
                    onClick = { createOpen = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.automations_new))
                }
            }
        },
    ) { _ ->
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
                }
                Text(
                    stringResource(Res.string.automations_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center),
                )
                if (canManage) {
                    IconButton(onClick = onRefresh, modifier = Modifier.align(Alignment.CenterEnd)) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                    }
                }
            }

            when {
                !state.paired || !state.online -> {
                    EmptyNoticeCard(
                        icon = Icons.Outlined.QrCodeScanner,
                        message = stringResource(Res.string.automations_not_connected),
                        actionLabel = stringResource(Res.string.cloud_drawer_pair_qr),
                        onAction = onPair,
                    )
                }
                !supported -> {
                    EmptyNoticeCard(
                        icon = Icons.Outlined.Schedule,
                        message = stringResource(Res.string.automations_unsupported_desktop),
                    )
                }
                state.loadingAutomations && state.automations.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.automations.isEmpty() -> {
                    EmptyNoticeCard(
                        icon = Icons.Outlined.Schedule,
                        message = stringResource(Res.string.automations_empty),
                        hint = stringResource(Res.string.automations_empty_hint),
                        actionLabel = stringResource(Res.string.automations_new),
                        onAction = { createOpen = true },
                    )
                }
                else -> {
                    LazyColumn(
                        Modifier.fillMaxSize().navigationBarsPadding(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val keyedAutomations = state.automations.withUniqueKeys { it.id }
                        items(keyedAutomations, key = { it.first }) { (_, task) ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(task.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val meta =
                                                listOfNotNull(
                                                    task.scheduleSummary.takeIf { it.isNotBlank() },
                                                    task.projectName.takeIf { it.isNotBlank() },
                                                ).joinToString(" · ")
                                            if (meta.isNotBlank()) {
                                                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        Switch(checked = task.enabled, onCheckedChange = { onToggle(task.id, it) })
                                    }
                                    if (task.prompt.isNotBlank()) {
                                        Text(
                                            task.prompt,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        val statusText =
                                            when {
                                                task.running -> stringResource(Res.string.automations_running)
                                                !task.lastStatus.isNullOrBlank() -> task.lastStatus
                                                !task.suspendedReason.isNullOrBlank() -> task.suspendedReason
                                                else -> ""
                                            }
                                        Text(
                                            statusText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (task.running) MaterialTheme.workColors.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(onClick = { onRunNow(task.id) }, enabled = !task.running) {
                                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.size(4.dp))
                                                Text(stringResource(Res.string.automations_run_now))
                                            }
                                            IconButton(onClick = { deleting = task }) {
                                                Icon(
                                                    Icons.Filled.Delete,
                                                    contentDescription = stringResource(Res.string.delete),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(72.dp)) }
                    }
                }
            }
        }
    }

    if (createOpen) {
        CreateAutomationDialog(
            onCreate = { req ->
                onCreate(req) { ok -> if (ok) createOpen = false }
            },
            onDismiss = { createOpen = false },
        )
    }

    deleting?.let { target ->
        AstraviaConfirmDialog(
            title = target.name,
            message = stringResource(Res.string.automations_delete_confirm),
            confirmLabel = stringResource(Res.string.delete),
            onConfirm = {
                onDelete(target.id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun EmptyNoticeCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
    hint: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(message, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                hint?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (actionLabel != null && onAction != null) {
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onAction, shape = RoundedCornerShape(22.dp)) {
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateAutomationDialog(
    onCreate: (RemoteAutomationCreateRequest) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var scheduleKind by remember { mutableStateOf("daily") }
    var timeText by remember { mutableStateOf("09:00") }
    var intervalText by remember { mutableStateOf("60") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.automations_new)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(Res.string.automations_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text(stringResource(Res.string.automations_prompt_label)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(Res.string.automations_schedule_label), style = MaterialTheme.typography.labelMedium)
                Picker(
                    listOf(
                        Segment(stringResource(Res.string.automations_schedule_daily), scheduleKind == "daily", "auto.daily") { scheduleKind = "daily" },
                        Segment(stringResource(Res.string.automations_schedule_weekly), scheduleKind == "weekly", "auto.weekly") { scheduleKind = "weekly" },
                        Segment(stringResource(Res.string.automations_schedule_interval), scheduleKind == "interval", "auto.interval") { scheduleKind = "interval" },
                    ),
                )
                if (scheduleKind == "interval") {
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { intervalText = it.filter(Char::isDigit) },
                        label = { Text(stringResource(Res.string.automations_interval_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(
                        value = timeText,
                        onValueChange = { timeText = it },
                        label = { Text(stringResource(Res.string.automations_time_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && prompt.isNotBlank(),
                onClick = {
                    val parts = timeText.split(":")
                    val hour = parts.getOrNull(0)?.trim()?.toIntOrNull()?.coerceIn(0, 23) ?: 9
                    val minute = parts.getOrNull(1)?.trim()?.toIntOrNull()?.coerceIn(0, 59) ?: 0
                    val every = intervalText.toIntOrNull()?.coerceIn(5, 7 * 24 * 60) ?: 60
                    onCreate(
                        RemoteAutomationCreateRequest(
                            name = name.trim(),
                            prompt = prompt.trim(),
                            scheduleKind = scheduleKind,
                            hour = hour,
                            minute = minute,
                            weekdays = listOf(1),
                            everyMinutes = every,
                        ),
                    )
                },
            ) { Text(stringResource(Res.string.automations_create_action)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
