package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.BatchCreationResult
import org.astravia.android.domain.remote.BatchOptions
import org.astravia.android.domain.remote.BatchRecovery
import org.astravia.android.resources.batch_editor_edit
import org.astravia.android.resources.batch_editor_retry_failed
import org.astravia.android.resources.batch_editor_reset_failed
import org.astravia.android.resources.batch_editor_resume_text
import org.astravia.android.domain.remote.RemoteBatchCreateRequest
import org.astravia.android.domain.remote.RemoteBatchProjectSummary
import org.astravia.android.domain.remote.RemoteBatchTaskItem
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.batch_delete_confirm
import org.astravia.android.resources.batch_delete_project
import org.astravia.android.resources.batch_delete_task
import org.astravia.android.resources.batch_editor_full
import org.astravia.android.resources.batch_editor_sandbox
import org.astravia.android.resources.batch_editor_title
import org.astravia.android.resources.queue_refresh
import org.astravia.android.resources.batch_empty
import org.astravia.android.resources.batch_offline
import org.astravia.android.resources.batch_open_session
import org.astravia.android.resources.batch_progress_summary
import org.astravia.android.resources.batch_reset
import org.astravia.android.resources.batch_resume
import org.astravia.android.resources.batch_retry
import org.astravia.android.resources.batch_run
import org.astravia.android.resources.batch_start
import org.astravia.android.resources.batch_stop
import org.astravia.android.resources.batch_title
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

@Composable
fun BatchTasksScreen(
    workState: MirrorState,
    onRefresh: () -> Unit,
    onRefreshProjects: suspend () -> Unit,
    onCreate: (RemoteBatchCreateRequest, (BatchCreationResult) -> Unit) -> Unit,
    onAction: (action: String, projectId: String, taskId: String?) -> Unit,
    onOptions: suspend (RemoteBatchProjectSummary?) -> BatchOptions?,
    onUpdate: suspend (RemoteBatchProjectSummary, RemoteBatchCreateRequest) -> Boolean,
    onRecover: suspend (RemoteBatchProjectSummary, BatchRecovery) -> Boolean,
    onOpenSession: (sessionId: String) -> Unit = {},
    onBack: () -> Unit,
) {
    val supported = workState.paired && workState.online && workState.link.desktop?.batchTasks == true
    var deletingProject by remember { mutableStateOf<RemoteBatchProjectSummary?>(null) }
    var deletingTask by remember { mutableStateOf<Pair<String, RemoteBatchTaskItem>?>(null) }

    val canCreate = supported && workState.link.desktop.batchCreate == true
    val advanced = supported && workState.link.desktop.batchConfiguration == true
    var editing by remember { mutableStateOf<RemoteBatchProjectSummary?>(null) }
    var review by remember { mutableStateOf<BatchReview?>(null) }
    var creating by remember { mutableStateOf(false) }
    val running = workState.batchProjects.any { it.running > 0 }
    LaunchedEffect(supported) { if (supported) onRefresh() }
    LaunchedEffect(supported, running) {
        if (supported && running) {
            while (true) {
                delay(3000L)
                onRefresh()
            }
        }
    }
    if ((canCreate && creating) || (advanced && editing != null)) {
        LaunchedEffect(Unit) { onRefreshProjects() }
        BatchProjectEditor(workState.projects, editing, advanced, onOptions, onUpdate, onCreate) {
            editing = null
            creating = false
        }
    }
    if (advanced) review?.let { BatchRecoveryDialog(it, onRecover) { review = null } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back)) }
            Text(stringResource(Res.string.batch_title), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (canCreate) {
                IconButton(onClick = { creating = true }, modifier = Modifier.testTag("batch.new")) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.batch_editor_title))
                }
            }
            if (supported) {
                IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, contentDescription = stringResource(Res.string.queue_refresh)) }
            }
        }
        when {
            !supported -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.batch_offline), color = MaterialTheme.astraviaExtra.secondaryText) }
            workState.loadingBatch && workState.batchProjects.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            workState.batchProjects.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.batch_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(workState.batchProjects, key = { it.id }) { project ->
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(project.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                if (advanced) {
                                    TextButton(onClick = { editing = project }, modifier = Modifier.testTag("batch.edit."+project.id)) {
                                        Text(stringResource(Res.string.batch_editor_edit))
                                    }
                                }
                                IconButton(onClick = { deletingProject = project }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(Res.string.batch_delete_project), tint = MaterialTheme.workColors.red, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (project.executionMode == "full-access") {
                                Text(stringResource(Res.string.batch_editor_full), color = MaterialTheme.colorScheme.error)
                            } else if (project.executionMode == "sandbox") {
                                Text(stringResource(Res.string.batch_editor_sandbox), style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                stringResource(Res.string.batch_progress_summary, project.completed, project.total, project.running, project.failed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.astraviaExtra.secondaryText,
                            )
                            LinearProgressIndicator(progress = { project.completed.toFloat() / project.total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onAction("start_project", project.id, null) }) { Text(stringResource(Res.string.batch_start), style = MaterialTheme.typography.labelSmall) }
                                OutlinedButton(onClick = { onAction("stop_project", project.id, null) }) { Text(stringResource(Res.string.batch_stop), style = MaterialTheme.typography.labelSmall) }
                                OutlinedButton(onClick = { onAction("reset_project", project.id, null) }) { Text(stringResource(Res.string.batch_reset), style = MaterialTheme.typography.labelSmall) }
                            }
                            if (advanced && project.tasks.any { it.status == "failed" }) {
                                Row {
                                    TextButton(onClick = { review = BatchReview(project, retry = true) }, modifier = Modifier.weight(1f).testTag("batch.retryFailed."+project.id)) {
                                        Text(stringResource(Res.string.batch_editor_retry_failed))
                                    }
                                    TextButton(onClick = { review = BatchReview(project) }, modifier = Modifier.weight(1f).testTag("batch.resetFailed."+project.id)) {
                                        Text(stringResource(Res.string.batch_editor_reset_failed))
                                    }
                                }
                            }
                            project.tasks.forEach { task ->
                                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(task.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (!task.error.isNullOrBlank()) {
                                            Text(task.error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.workColors.red, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (!task.sessionId.isNullOrBlank()) {
                                        IconButton(onClick = { onOpenSession(task.sessionId) }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = stringResource(Res.string.batch_open_session), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    Text(task.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.astraviaExtra.secondaryText)
                                    when (task.status) {
                                        "failed" -> TextButton(onClick = { onAction("retry_task", project.id, task.id) }) { Text(stringResource(Res.string.batch_retry)) }
                                        "paused" -> TextButton(onClick = { onAction("resume_task", project.id, task.id) }) { Text(stringResource(Res.string.batch_resume)) }
                                        "running" -> TextButton(onClick = { onAction("stop_task", project.id, task.id) }) { Text(stringResource(Res.string.batch_stop)) }
                                        "pending" -> TextButton(onClick = { onAction("run_task", project.id, task.id) }) { Text(stringResource(Res.string.batch_run)) }
                                    }
                                    if (task.status != "running") {
                                        IconButton(onClick = { deletingTask = project.id to task }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(Res.string.batch_delete_task), tint = MaterialTheme.workColors.red, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                if (advanced && task.status == "paused") {
                                    TextButton(onClick = { review = BatchReview(project, task) }, modifier = Modifier.testTag("batch.resume."+task.id)) {
                                        Text(stringResource(Res.string.batch_editor_resume_text))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deletingProject?.let { project ->
        AstraviaConfirmDialog(
            title = project.name,
            message = stringResource(Res.string.batch_delete_confirm),
            confirmLabel = stringResource(Res.string.batch_delete_project),
            onConfirm = {
                onAction("delete_project", project.id, null)
                deletingProject = null
            },
            onDismiss = { deletingProject = null },
        )
    }

    deletingTask?.let { (projectId, task) ->
        AstraviaConfirmDialog(
            title = task.name,
            message = stringResource(Res.string.batch_delete_confirm),
            confirmLabel = stringResource(Res.string.batch_delete_task),
            onConfirm = {
                onAction("delete_task", projectId, task.id)
                deletingTask = null
            },
            onDismiss = { deletingTask = null },
        )
    }
}
