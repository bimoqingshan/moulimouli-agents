package org.astravia.android.ui.cloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.astravia.android.domain.cloud.CloudConversationSummary
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.CloudWorkspaceChange
import org.astravia.android.domain.cloud.CloudWorkspaceResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.cloud_chat_untitled
import org.astravia.android.resources.cloud_new_chat
import org.astravia.android.resources.cloud_files_title
import org.astravia.android.resources.cloud_files_workspace_delete
import org.astravia.android.resources.cloud_git_workspace_delete
import org.astravia.android.resources.cloud_workspace_add
import org.astravia.android.resources.cloud_workspace_all
import org.astravia.android.resources.cloud_workspace_busy
import org.astravia.android.resources.cloud_workspace_confirm
import org.astravia.android.resources.cloud_workspace_conflict
import org.astravia.android.resources.cloud_workspace_delete
import org.astravia.android.resources.cloud_workspace_delete_body
import org.astravia.android.resources.cloud_workspace_edit
import org.astravia.android.resources.cloud_workspace_failed
import org.astravia.android.resources.cloud_workspace_hint
import org.astravia.android.resources.cloud_workspace_instructions
import org.astravia.android.resources.cloud_workspace_limit
import org.astravia.android.resources.cloud_workspace_missing
import org.astravia.android.resources.cloud_workspace_move
import org.astravia.android.resources.cloud_workspace_move_body
import org.astravia.android.resources.cloud_workspace_name
import org.astravia.android.resources.cloud_workspace_remove
import org.astravia.android.resources.cloud_workspace_root
import org.astravia.android.resources.cloud_workspace_title
import org.astravia.android.resources.cloud_schedule_unread
import org.astravia.android.resources.cloud_schedule_space_blocked
import org.astravia.android.resources.cloud_schedule_stale_count
import org.astravia.android.resources.cloud_workspace_unknown
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CloudState.cloudWorkspaceName(id: String): String = when {
    id.isEmpty() -> stringResource(Res.string.cloud_workspace_root)
    else -> workspaces?.find { it.id == id }?.name ?: stringResource(Res.string.cloud_workspace_unknown)
}

@Composable
internal fun ScheduleUnread(count: Int, modifier: Modifier = Modifier) {
    if (count > 0) Text(stringResource(Res.string.cloud_schedule_unread, count), modifier,
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
}

@Composable
internal fun CloudChatHeading(state: CloudState, onFiles: ((String) -> Unit)?) {
    if (state.workspaces == null && state.activeWorkspaceId.isEmpty()) return
    val title = state.activeChat?.title.orEmpty().ifBlank {
        stringResource(if (state.activeConversationId == null) Res.string.cloud_new_chat else Res.string.cloud_chat_untitled)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            state.cloudWorkspaceName(state.activeWorkspaceId) + " · " + title,
            Modifier.weight(1f).padding(horizontal = 18.dp, vertical = 4.dp).testTag("cloud.workspace.heading"),
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
        )
        val unread = if (state.activeWorkspaceId.isEmpty()) state.scheduleUnread.values.sum()
            else state.scheduleUnread[state.activeWorkspaceId] ?: 0
        ScheduleUnread(unread, Modifier.padding(end = 8.dp).testTag("cloud.schedule.heading"))
        if (state.workspaceFiles && state.activeWorkspaceId.isNotEmpty() && onFiles != null) {
            TextButton(onClick = { onFiles(state.activeWorkspaceId) }, modifier = Modifier.testTag("cloud.files.open")) {
                Text(stringResource(Res.string.cloud_files_title))
            }
        }
    }
}

@Composable
internal fun CloudWorkspaceDialog(
    state: CloudState,
    moving: CloudConversationSummary?,
    onFiles: ((String) -> Unit)?,
    onSelect: (String) -> Unit,
    onApply: suspend (CloudWorkspaceChange) -> CloudWorkspaceResult,
    onDismiss: () -> Unit,
) {
    val spaces = state.workspaces ?: return
    val scope = rememberCoroutineScope()
    var change by remember(moving) { mutableStateOf<CloudWorkspaceChange?>(null) }
    var feedback by remember { mutableStateOf<CloudWorkspaceResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    val current = change
    val title = when (current) {
        is CloudWorkspaceChange.Save -> if (current.original == null) Res.string.cloud_workspace_add else Res.string.cloud_workspace_edit
        is CloudWorkspaceChange.Delete -> Res.string.cloud_workspace_delete
        else -> if (moving != null) Res.string.cloud_workspace_move else Res.string.cloud_workspace_title
    }
    val dismiss = {
        if (!busy) {
            if (current == null || feedback != null) onDismiss() else change = null
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val error = when (feedback) {
                    CloudWorkspaceResult.HasSchedules -> Res.string.cloud_schedule_space_blocked
                    CloudWorkspaceResult.Missing -> Res.string.cloud_workspace_missing
                    CloudWorkspaceResult.Conflict -> Res.string.cloud_workspace_conflict
                    CloudWorkspaceResult.Busy -> Res.string.cloud_workspace_busy
                    CloudWorkspaceResult.Failed -> Res.string.cloud_workspace_failed
                    else -> null
                }
                if (error != null) Text(stringResource(error), Modifier.testTag("cloud.workspace.problem"), color = MaterialTheme.colorScheme.error)
                when (current) {
                    is CloudWorkspaceChange.Save -> {
                        Text(stringResource(Res.string.cloud_workspace_hint), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            current.name, { change = current.copy(name = it); feedback = null }, singleLine = true, enabled = !busy,
                            label = { Text(stringResource(Res.string.cloud_workspace_name)) }, isError = current.name.isNotEmpty() && !current.validName,
                            modifier = Modifier.fillMaxWidth().testTag("cloud.workspace.name"),
                        )
                        OutlinedTextField(
                            current.instructions, { change = current.copy(instructions = it); feedback = null }, minLines = 3, maxLines = 7,
                            enabled = !busy, label = { Text(stringResource(Res.string.cloud_workspace_instructions)) },
                            isError = !current.validInstructions, modifier = Modifier.fillMaxWidth().testTag("cloud.workspace.instructions"),
                        )
                        Text(stringResource(Res.string.cloud_workspace_limit, current.instructionLength),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    is CloudWorkspaceChange.Delete -> Text(stringResource(
                        when {
                            state.workspaceGit -> Res.string.cloud_git_workspace_delete
                            state.workspaceFiles -> Res.string.cloud_files_workspace_delete
                            else -> Res.string.cloud_workspace_delete_body
                        },
                        current.workspace.name,
                    ))
                    is CloudWorkspaceChange.Move -> Text(stringResource(
                        Res.string.cloud_workspace_move_body, current.chat.title.ifBlank { stringResource(Res.string.cloud_chat_untitled) },
                        state.cloudWorkspaceName(current.workspaceId),
                    ))
                    null -> {
                        if (moving == null) {
                            if (state.workspaceFiles && state.workspaceFilterId.isNotEmpty() && onFiles != null) {
                                TextButton(
                                    onClick = { onDismiss(); onFiles(state.workspaceFilterId) },
                                    modifier = Modifier.testTag("cloud.files.menu"),
                                ) { Text(stringResource(Res.string.cloud_files_title) + " · " + state.cloudWorkspaceName(state.workspaceFilterId)) }
                            }
                            TextButton(onClick = { onSelect("") }, modifier = Modifier.testTag("cloud.workspace.all")) {
                                Text(stringResource(Res.string.cloud_workspace_all))
                            }
                        } else if (moving.workspaceId.isNotEmpty()) {
                            TextButton(onClick = { change = CloudWorkspaceChange.Move(moving, "") },
                                modifier = Modifier.testTag("cloud.workspace.ungroup")) { Text(stringResource(Res.string.cloud_workspace_remove)) }
                        }
                        if (state.scheduleRefreshFailed) Text(stringResource(Res.string.cloud_schedule_stale_count),
                            color = MaterialTheme.colorScheme.error)
                        spaces.forEach { space ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    enabled = moving?.workspaceId != space.id,
                                    onClick = {
                                        if (moving == null) onSelect(space.id)
                                        else change = CloudWorkspaceChange.Move(moving, space.id)
                                    },
                                    modifier = Modifier.weight(1f).testTag("cloud.workspace.pick." + space.id),
                                ) {
                                    Column {
                                        Text(space.name)
                                        ScheduleUnread(state.scheduleUnread[space.id] ?: 0, Modifier.testTag("cloud.schedule.unread." + space.id))
                                    }
                                }
                                if (moving == null) {
                                    IconButton(onClick = { change = CloudWorkspaceChange.Save(space) },
                                        modifier = Modifier.testTag("cloud.workspace.edit." + space.id)) {
                                        Icon(Icons.Outlined.Edit, stringResource(Res.string.cloud_workspace_edit))
                                    }
                                    IconButton(onClick = { change = CloudWorkspaceChange.Delete(space) },
                                        modifier = Modifier.testTag("cloud.workspace.delete." + space.id)) {
                                        Icon(Icons.Outlined.Delete, stringResource(Res.string.cloud_workspace_delete))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (current == null) {
                if (moving == null) TextButton(onClick = { change = CloudWorkspaceChange.Save(null) },
                    modifier = Modifier.testTag("cloud.workspace.add")) { Text(stringResource(Res.string.cloud_workspace_add)) }
            } else {
                val valid = current !is CloudWorkspaceChange.Save || current.valid &&
                    (current.original == null || current != CloudWorkspaceChange.Save(current.original))
                TextButton(
                    enabled = !busy && valid && feedback != CloudWorkspaceResult.Conflict && feedback != CloudWorkspaceResult.Missing,
                    onClick = {
                        busy = true
                        scope.launch {
                            val result = onApply(current)
                            busy = false
                            if (result == CloudWorkspaceResult.Applied) onDismiss() else feedback = result
                        }
                    },
                    modifier = Modifier.testTag("cloud.workspace.confirm"),
                ) {
                    Text(stringResource(if (current is CloudWorkspaceChange.Delete) Res.string.cloud_workspace_delete else Res.string.cloud_workspace_confirm))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss, enabled = !busy, modifier = Modifier.testTag("cloud.workspace.cancel")) {
                Text(stringResource(if (current == null) Res.string.close else Res.string.cancel))
            }
        },
    )
}
