package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.memory_cloud_enable
import org.astravia.android.resources.memory_cloud_hint
import org.astravia.android.resources.memory_cloud_placeholder
import org.astravia.android.resources.memory_cloud_section
import org.astravia.android.resources.memory_desktop_offline
import org.astravia.android.resources.memory_desktop_section
import org.astravia.android.resources.memory_save_failed
import org.astravia.android.resources.memory_saved
import org.astravia.android.resources.memory_scope_project
import org.astravia.android.resources.memory_scope_user
import org.astravia.android.resources.memory_title
import org.astravia.android.resources.memory_select_project
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.save
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

@Composable
fun MemoryScreen(
    cloudMemoryEnabled: Boolean,
    cloudMemoryText: String,
    workState: MirrorState,
    onCloudMemoryEnabled: (Boolean) -> Unit,
    onSaveCloudMemory: (String) -> Unit,
    onLoadDesktopMemory: (String?) -> Unit,
    onSaveDesktopMemory: (scope: String, content: String, cwd: String?, onDone: (Boolean) -> Unit) -> Unit,
    onBack: () -> Unit,
) {
    var cloudDraft by remember(cloudMemoryText) { mutableStateOf(cloudMemoryText) }
    val desktopId = workState.desktop?.desktopIdentityKey
    val projects = workState.projects.filterNot { it.isConversation }
    var projectMode by remember(desktopId) { mutableStateOf(false) }
    var selectedCwd by remember(desktopId) { mutableStateOf<String?>(null) }
    var menuOpen by remember(desktopId) { mutableStateOf(false) }
    val project = projects.firstOrNull { it.cwd == selectedCwd }
    val projectScope = projectMode && projects.isNotEmpty()
    val cwd = if (projectScope) project?.cwd else null
    val hasTarget = !projectScope || cwd != null
    val memory = workState.memory.takeIf { hasTarget && workState.memoryCwd == cwd && !workState.loadingMemory }
    val file = if (projectScope) memory?.project else memory?.user
    var desktopDraft by remember(desktopId, projectScope, cwd, file) { mutableStateOf(file?.content.orEmpty()) }
    var saving by remember(desktopId, projectScope, cwd) { mutableStateOf(false) }
    // A late save reports back only to the editor that started it.
    var notice by remember(desktopId, projectScope, cwd) { mutableStateOf<String?>(null) }
    var noticeError by remember(desktopId, projectScope, cwd) { mutableStateOf(false) }

    val savedText = stringResource(Res.string.memory_saved)
    val failedText = stringResource(Res.string.memory_save_failed)
    val desktopSupported = workState.link.desktop?.memory == true

    LaunchedEffect(desktopId, workState.paired, workState.online, desktopSupported, projectScope, cwd) {
        notice = null
        if (workState.paired && workState.online && desktopSupported && hasTarget) onLoadDesktopMemory(cwd)
    }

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
                stringResource(Res.string.memory_title),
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            notice?.let { msg ->
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (noticeError) MaterialTheme.workColors.red else MaterialTheme.workColors.green,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            // Cloud personal memory card
            Text(
                stringResource(Res.string.memory_cloud_section),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SettingsCard {
                SettingsToggleRow(
                    leading = { SettingsIconBadge(Icons.Filled.Psychology, MouliBadgeColors.Blue) },
                    title = stringResource(Res.string.memory_cloud_enable),
                    checked = cloudMemoryEnabled,
                    onCheckedChange = onCloudMemoryEnabled,
                )
                SettingsRowDivider()
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(Res.string.memory_cloud_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = cloudDraft,
                        onValueChange = { cloudDraft = it },
                        placeholder = { Text(stringResource(Res.string.memory_cloud_placeholder)) },
                        minLines = 4,
                        maxLines = 10,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            onSaveCloudMemory(cloudDraft.trim())
                            noticeError = false
                            notice = savedText
                        },
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(Res.string.save))
                    }
                }
            }

            // Desktop MEMORY.md card
            Text(
                stringResource(Res.string.memory_desktop_section),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp),
            )
            SettingsCard {
                if (!workState.paired || !workState.online || !desktopSupported) {
                    Text(
                        stringResource(Res.string.memory_desktop_offline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (projects.isNotEmpty()) {
                            Picker(
                                listOf(
                                    Segment(stringResource(Res.string.memory_scope_user), !projectScope, "memory.user") { projectMode = false },
                                    Segment(stringResource(Res.string.memory_scope_project), projectScope, "memory.project") { projectMode = true },
                                ),
                            )
                        }
                        if (projectScope) {
                            Box {
                                TextButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("memory.selectProject")) {
                                    Text(project?.let { "${it.name} · ${it.cwd}" } ?: stringResource(Res.string.memory_select_project))
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    projects.forEach { item ->
                                        DropdownMenuItem(
                                            text = { Text("${item.name} · ${item.cwd}") },
                                            onClick = { selectedCwd = item.cwd; menuOpen = false },
                                        )
                                    }
                                }
                            }
                        }
                        when {
                            !hasTarget -> Unit
                            workState.loadingMemory -> CircularProgressIndicator()
                            file == null -> TextButton(onClick = { onLoadDesktopMemory(cwd) }) { Text(stringResource(Res.string.files_retry)) }
                            else -> {
                                OutlinedTextField(
                                    value = desktopDraft,
                                    onValueChange = { desktopDraft = it },
                                    enabled = !saving,
                                    minLines = 5,
                                    maxLines = 14,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("memory.editor"),
                                )
                                Button(
                                    enabled = !saving,
                                    onClick = {
                                        saving = true
                                        onSaveDesktopMemory(if (projectScope) "project" else "user", desktopDraft, cwd) { ok ->
                                            saving = false
                                            noticeError = !ok
                                            notice = if (ok) savedText else failedText
                                        }
                                    },
                                    shape = RoundedCornerShape(22.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("memory.save"),
                                ) { Text(stringResource(Res.string.save)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
