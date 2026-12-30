package org.astravia.android.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.domain.remote.RemoteAutomationPolicy
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.task_activation_paused
import org.astravia.android.resources.retarget_task_review
import org.astravia.android.resources.retarget_task_confirm
import org.astravia.android.resources.retarget_task_hint
import org.astravia.android.resources.dedicated_task_hint
import org.astravia.android.resources.dedicated_task_review
import org.astravia.android.resources.automation_target_select
import org.astravia.android.resources.automation_target_search
import org.astravia.android.resources.automation_target_none
import org.astravia.android.resources.automation_target_more
import org.astravia.android.resources.automation_target_review
import org.astravia.android.resources.automation_target_new_chat
import org.astravia.android.resources.task_agent_inherit
import org.astravia.android.resources.task_agent_unavailable
import org.astravia.android.resources.automation_target_confirm
import org.astravia.android.resources.automation_target_unavailable
import org.astravia.android.resources.cancel
import org.astravia.android.resources.scheduled_permission
import org.astravia.android.resources.work_conversation
import org.astravia.android.ui.design.AstraviaSheet
import org.astravia.android.ui.home.worktreeLabel
import org.astravia.android.ui.i18n.relativeTimeLabel
import org.astravia.android.ui.work.workSessionTitle
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AutomationChatLabel(chat: RemoteSessionSummary) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(workSessionTitle(chat.title), maxLines = 2, overflow = TextOverflow.Ellipsis)
        chat.preview?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(
            listOfNotNull(worktreeLabel(chat.worktree), relativeTimeLabel(chat.updatedAt)).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
internal fun AutomationChatPicker(
    state: MirrorState,
    project: String?,
    loadMore: () -> Unit,
    onDismiss: () -> Unit,
    choose: (String) -> Unit,
) {
    var query by remember(project) { mutableStateOf("") }
    val matches = remember(state.sessions, project, query) {
        val term = query.trim()
        state.sessions.filter { chat ->
            chat.allowsAutomation(project) && (term.isEmpty() || chat.title.contains(term, ignoreCase = true) ||
                chat.preview?.contains(term, ignoreCase = true) == true)
        }
    }
    AstraviaSheet(onDismiss = onDismiss, expanded = true, title = stringResource(Res.string.automation_target_select)) { close ->
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(Res.string.automation_target_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("auto.search"),
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("auto.targets")) {
                if (matches.isEmpty() && !state.loadingMoreSessions) item {
                    Text(stringResource(Res.string.automation_target_none))
                }
                items(matches, key = { it.id }) { chat ->
                    Column(Modifier.fillMaxWidth().testTag("auto.target.${chat.id}").clickable { choose(chat.id) }.padding(vertical = 12.dp)) {
                        AutomationChatLabel(chat)
                    }
                }
                if (state.loadingMoreSessions) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (state.nextSessionsBefore != null) item {
                    TextButton(onClick = loadMore, modifier = Modifier.testTag("auto.earlier")) {
                        Text(stringResource(Res.string.automation_target_more))
                    }
                }
            }
            TextButton(onClick = close) { Text(stringResource(Res.string.cancel)) }
        }
    }
}

@Composable
internal fun ConfirmChatBinding(
    request: RemoteAutomationCreateRequest,
    chat: RemoteSessionSummary?,
    conversation: Boolean,
    agentName: String?,
    ready: Boolean,
    policy: RemoteAutomationPolicy?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            val title = when {
                request.retarget -> Res.string.retarget_task_review
                request.dedicated -> Res.string.dedicated_task_review
                else -> Res.string.automation_target_review
            }
            Text(stringResource(title))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(request.name, style = MaterialTheme.typography.titleMedium)
                val project = when {
                    conversation -> stringResource(Res.string.work_conversation)
                    chat != null -> "${chat.projectName} · ${chat.projectCwd}"
                    else -> request.projectCwd.orEmpty()
                }
                Text(project)
                if (request.boundSessionId != null) {
                    if (chat != null) {
                        AutomationChatLabel(chat)
                        Text(stringResource(Res.string.task_agent_inherit))
                    } else Text(stringResource(Res.string.automation_target_unavailable))
                } else {
                    Text(stringResource(if (request.dedicated) Res.string.dedicated_task_hint else Res.string.automation_target_new_chat))
                    if (request.agentProfileId != null) Text(agentName ?: stringResource(Res.string.task_agent_unavailable))
                }
                if (request.retarget) {
                    Text(stringResource(Res.string.retarget_task_hint))
                    Text(policy.summary(includeDisabled = true), modifier = Modifier.testTag("auto.confirmPolicy"))
                }
                Text(
                    stringResource(if (request.enabled) Res.string.scheduled_permission else Res.string.task_activation_paused),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = ready, modifier = Modifier.testTag("auto.confirm")) {
                Text(stringResource(if (request.retarget) Res.string.retarget_task_confirm else Res.string.automation_target_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("auto.cancelBind")) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
