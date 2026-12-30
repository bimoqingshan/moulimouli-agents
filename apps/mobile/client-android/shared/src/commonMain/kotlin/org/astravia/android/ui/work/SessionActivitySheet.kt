package org.astravia.android.ui.work

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.RemoteGitStatusEntry
import org.astravia.android.domain.remote.RemoteGitStatusResponse
import org.astravia.android.resources.panel_git_status_partial
import org.astravia.android.domain.remote.RemoteSessionActivitySnapshot
import org.astravia.android.domain.work.ToolOutput
import org.astravia.android.resources.Res
import org.astravia.android.resources.task_output_open
import org.astravia.android.resources.task_output_title
import org.astravia.android.resources.close
import org.astravia.android.resources.panel_git_empty
import org.astravia.android.resources.panel_git_not_repo
import org.astravia.android.resources.panel_mode_default
import org.astravia.android.resources.panel_mode_plan
import org.astravia.android.resources.panel_plan_approve
import org.astravia.android.resources.panel_plan_empty
import org.astravia.android.resources.panel_plan_feedback_placeholder
import org.astravia.android.resources.panel_plan_pending_review
import org.astravia.android.resources.panel_plan_revise
import org.astravia.android.resources.panel_tab_files
import org.astravia.android.resources.panel_tab_git
import org.astravia.android.resources.panel_tab_plan
import org.astravia.android.resources.panel_tab_tasks
import org.astravia.android.resources.panel_tab_todo
import org.astravia.android.resources.panel_tasks_clear_finished
import org.astravia.android.resources.panel_tasks_empty
import org.astravia.android.resources.panel_tasks_stop
import org.astravia.android.resources.panel_todo_clear
import org.astravia.android.resources.panel_todo_empty
import org.astravia.android.ui.chat.MarkdownContent
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.theme.astraviaExtra

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionActivitySheet(
    fileSource: FileSource,
    onOpenFile: (String) -> Unit,
    onLoadActivity: suspend () -> RemoteSessionActivitySnapshot,
    onActivityAction: suspend (action: String, taskId: String?, permissionMode: String?) -> Boolean = { _, _, _ -> false },
    onRespondPlan: suspend (requestId: String, decision: String, feedback: String?) -> Boolean = { _, _, _ -> false },
    onLoadGitStatus: suspend () -> RemoteGitStatusResponse = { RemoteGitStatusResponse() },
    onDismiss: () -> Unit,
    active: Boolean = false,
    startOnPlan: Boolean = false,
    gitDiff: Boolean = false,
    activityEnabled: Boolean = true,
    fileRead: Boolean = true,
    fileManagement: Boolean? = null,
    onLoadTaskOutput: (suspend (String) -> ToolOutput)? = null,
) {
    val scope = rememberCoroutineScope()
    var tab by remember(activityEnabled, fileRead) {
        val initial = when {
            startOnPlan && activityEnabled -> 1
            fileRead -> 0
            else -> 4
        }
        mutableIntStateOf(initial)
    }
    var activity by remember { mutableStateOf(RemoteSessionActivitySnapshot()) }
    var gitStatus by remember { mutableStateOf(RemoteGitStatusResponse()) }
    var inspecting by remember(fileSource, gitDiff) { mutableStateOf<RemoteGitStatusEntry?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingGit by remember { mutableStateOf(false) }
    var planFeedback by remember(activity.plan?.pendingRequestId) { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    suspend fun refreshActivity() {
        loading = true
        activity = onLoadActivity()
        loading = false
    }

    fun submitReview(requestId: String, decision: String) {
        if (submitting) return
        submitting = true
        scope.launch {
            try {
                if (onRespondPlan(requestId, decision, planFeedback.trim().ifBlank { null })) {
                    planFeedback = ""
                    if (startOnPlan) onDismiss() else refreshActivity()
                }
            } finally {
                submitting = false
            }
        }
    }

    suspend fun refreshGit() {
        loadingGit = true
        gitStatus = onLoadGitStatus()
        loadingGit = false
    }

    LaunchedEffect(tab) {
        when (tab) {
            1, 2, 3 -> refreshActivity()
            4 -> refreshGit()
        }
    }

    var selectedTask by remember(fileSource, onLoadTaskOutput != null) { mutableStateOf<String?>(null) }
    val taskId = selectedTask
    if (taskId != null && onLoadTaskOutput != null) {
        OutputSheet(
            title = stringResource(Res.string.task_output_title),
            id = taskId,
            command = true,
            load = { onLoadTaskOutput(taskId) },
            dismiss = { selectedTask = null },
        )
        return
    }

    inspecting?.let { entry ->
        GitDiffDialog(
            fileSource, entry,
            onOpenFile = if (fileRead) ({ inspecting = null; onOpenFile(entry.path) }) else null,
            onDismiss = { inspecting = null },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    Picker(
                        options =
                            listOfNotNull(
                                if (fileRead) Segment(stringResource(Res.string.panel_tab_files), tab == 0, "panel.files") { tab = 0 } else null,
                                if (activityEnabled) Segment(stringResource(Res.string.panel_tab_plan), tab == 1, "panel.plan") { tab = 1 } else null,
                                if (activityEnabled) Segment(stringResource(Res.string.panel_tab_todo), tab == 2, "panel.todo") { tab = 2 } else null,
                                if (activityEnabled) Segment(stringResource(Res.string.panel_tab_tasks), tab == 3, "panel.tasks") { tab = 3 } else null,
                                Segment(stringResource(Res.string.panel_tab_git), tab == 4, "panel.git") { tab = 4 },
                            ),
                    )
                }
                if (tab != 0) {
                    IconButton(onClick = { scope.launch { if (tab == 4) refreshGit() else refreshActivity() } }) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                }
            }

            when (tab) {
                0 -> FilesPanelContent(source = fileSource, onOpenFile = onOpenFile, active = active, management = fileManagement)
                1 -> {
                    val mode = activity.permissionMode ?: activity.plan?.permissionMode ?: "default"
                    val plan = activity.plan
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Picker(
                            options =
                                listOf(
                                    Segment(stringResource(Res.string.panel_mode_default), mode != "plan", "mode.default") {
                                        scope.launch {
                                            onActivityAction("set_permission_mode", null, "default")
                                            refreshActivity()
                                        }
                                    },
                                    Segment(stringResource(Res.string.panel_mode_plan), mode == "plan", "mode.plan") {
                                        scope.launch {
                                            onActivityAction("set_permission_mode", null, "plan")
                                            refreshActivity()
                                        }
                                    },
                                ),
                        )
                        when {
                            loading && plan == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            plan == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(Res.string.panel_plan_empty), color = MaterialTheme.astraviaExtra.secondaryText)
                            }
                            else -> {
                                if (!plan.pendingRequestId.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.workColors.orange.copy(alpha = 0.12f),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                stringResource(Res.string.panel_plan_pending_review),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.workColors.orange,
                                            )
                                            OutlinedTextField(
                                                value = planFeedback,
                                                onValueChange = { planFeedback = it },
                                                placeholder = { Text(stringResource(Res.string.panel_plan_feedback_placeholder)) },
                                                modifier = Modifier.fillMaxWidth(),
                                                maxLines = 3,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    enabled = !submitting,
                                                    onClick = { submitReview(plan.pendingRequestId, "approve") },
                                                ) { Text(stringResource(Res.string.panel_plan_approve)) }
                                                OutlinedButton(
                                                    enabled = !submitting,
                                                    onClick = { submitReview(plan.pendingRequestId, "revise") },
                                                ) { Text(stringResource(Res.string.panel_plan_revise)) }
                                            }
                                        }
                                    }
                                }
                                Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.astraviaExtra.accentBlue.copy(alpha = 0.14f)) {
                                    Text(plan.status, color = MaterialTheme.astraviaExtra.accentBlue, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                }
                                if (plan.content.isNotBlank()) {
                                    MarkdownContent(plan.content)
                                }
                            }
                        }
                    }
                }
                2 -> {
                    val todos = activity.todos
                    when {
                        loading && todos.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        todos.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.panel_todo_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
                        else -> {
                            val done = todos.count { it.status == "done" }
                            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("$done / ${todos.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.astraviaExtra.secondaryText, modifier = Modifier.weight(1f))
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                onActivityAction("clear_todos", null, null)
                                                refreshActivity()
                                            }
                                        },
                                    ) { Text(stringResource(Res.string.panel_todo_clear), color = MaterialTheme.workColors.red) }
                                }
                                LinearProgressIndicator(progress = { done.toFloat() / todos.size.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                                    items(todos, key = { it.id }) { item ->
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Icon(
                                                imageVector =
                                                    when (item.status) {
                                                        "done" -> Icons.Filled.CheckCircle
                                                        "in_progress" -> Icons.Filled.Schedule
                                                        else -> Icons.Filled.RadioButtonUnchecked
                                                    },
                                                contentDescription = null,
                                                tint =
                                                    when (item.status) {
                                                        "done" -> MaterialTheme.workColors.green
                                                        "in_progress" -> MaterialTheme.astraviaExtra.accentBlue
                                                        else -> MaterialTheme.astraviaExtra.secondaryText
                                                    },
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    item.content,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    textDecoration = if (item.status == "done") TextDecoration.LineThrough else null,
                                                )
                                                if (!item.activeForm.isNullOrBlank() && item.status == "in_progress") {
                                                    Text(item.activeForm, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.astraviaExtra.secondaryText)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                3 -> {
                    val tasks = activity.backgroundTasks
                    val hasFinished = tasks.any { it.status != "running" && it.status != "queued" && it.status != "pending" }
                    when {
                        loading && tasks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        tasks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.panel_tasks_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
                        else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (hasFinished) {
                                item(key = "clear_finished") {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                onActivityAction("clear_finished", null, null)
                                                refreshActivity()
                                            }
                                        },
                                    ) { Text(stringResource(Res.string.panel_tasks_clear_finished)) }
                                }
                            }
                            items(tasks, key = { "${it.kind}:${it.id}" }) { task ->
                                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(
                                            when (task.kind) {
                                                "subagent" -> Icons.Outlined.Group
                                                "mcp" -> Icons.Outlined.Extension
                                                else -> Icons.Outlined.Terminal
                                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.astraviaExtra.accentBlue,
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(task.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (!task.detail.isNullOrBlank()) {
                                                Text(task.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.astraviaExtra.secondaryText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                            if (task.kind == "bash" && onLoadTaskOutput != null) {
                                                TextButton(
                                                    onClick = { selectedTask = task.id },
                                                    modifier = Modifier.testTag("task.output.open.${task.id}"),
                                                ) { Text(stringResource(Res.string.task_output_open)) }
                                            }
                                        }
                                        if (task.status == "running") {
                                            TextButton(
                                                onClick = {
                                                    val act = if (task.kind == "subagent") "interrupt_subagent" else "kill_task"
                                                    scope.launch {
                                                        onActivityAction(act, task.id, null)
                                                        refreshActivity()
                                                    }
                                                },
                                            ) { Text(stringResource(Res.string.panel_tasks_stop), color = MaterialTheme.workColors.red) }
                                        } else {
                                            Box(Modifier.background(MaterialTheme.workColors.card2, RoundedCornerShape(999.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                                Text(task.status, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    when {
                        loadingGit && !gitStatus.isRepo && gitStatus.entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        !gitStatus.isRepo -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.panel_git_not_repo), color = MaterialTheme.astraviaExtra.secondaryText) }
                        gitStatus.entries.isEmpty() && !gitStatus.truncated -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.panel_git_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
                        else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (gitStatus.truncated) {
                                item(key = "partial") {
                                    Text(stringResource(Res.string.panel_git_status_partial), color = MaterialTheme.workColors.orange)
                                }
                            }
                            if (!gitStatus.branch.isNullOrBlank()) {
                                item(key = "branch") {
                                    Text(gitStatus.branch.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.astraviaExtra.secondaryText, modifier = Modifier.padding(bottom = 4.dp))
                                }
                            }
                            items(gitStatus.entries, key = { "${it.status}:${it.path}" }) { entry ->
                                val deleted = entry.status.contains('D')
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth().then(
                                        when {
                                            gitDiff -> Modifier.clickable { inspecting = entry }
                                            !deleted && fileRead -> Modifier.clickable { onOpenFile(entry.path) }
                                            else -> Modifier
                                        },
                                    ),
                                ) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            entry.status.trim(),
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color =
                                                when {
                                                    deleted -> MaterialTheme.workColors.red
                                                    entry.status == "??" || entry.status.contains('A') -> MaterialTheme.workColors.green
                                                    else -> MaterialTheme.workColors.orange
                                                },
                                        )
                                        Text(entry.path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
