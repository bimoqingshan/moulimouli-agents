package org.astravia.android.ui.cloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.astravia.android.domain.cloud.CloudSchedule
import org.astravia.android.domain.cloud.CloudScheduleRun
import org.astravia.android.domain.cloud.CloudSchedules
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_files_back
import org.astravia.android.resources.cloud_files_delete
import org.astravia.android.resources.cloud_files_refresh
import org.astravia.android.resources.cloud_run_cut
import org.astravia.android.resources.cloud_run_file
import org.astravia.android.resources.cloud_run_input_none
import org.astravia.android.resources.cloud_run_running
import org.astravia.android.resources.cloud_run_status
import org.astravia.android.resources.cloud_run_stderr
import org.astravia.android.resources.cloud_run_stdout
import org.astravia.android.resources.cloud_schedule_active
import org.astravia.android.resources.cloud_schedule_busy
import org.astravia.android.resources.cloud_schedule_completed
import org.astravia.android.resources.cloud_schedule_disabled
import org.astravia.android.resources.cloud_schedule_due
import org.astravia.android.resources.cloud_schedule_empty
import org.astravia.android.resources.cloud_schedule_history
import org.astravia.android.resources.cloud_schedule_inputs
import org.astravia.android.resources.cloud_schedule_interrupted
import org.astravia.android.resources.cloud_schedule_mark_failed
import org.astravia.android.resources.cloud_schedule_next
import org.astravia.android.resources.cloud_schedule_no_items
import org.astravia.android.resources.cloud_schedule_no_runs
import org.astravia.android.resources.cloud_schedule_pause
import org.astravia.android.resources.cloud_schedule_paused
import org.astravia.android.resources.cloud_schedule_remove
import org.astravia.android.resources.cloud_schedule_stale
import org.astravia.android.resources.cloud_schedule_started
import org.astravia.android.resources.cloud_schedule_title
import org.astravia.android.resources.cloud_schedule_unavailable
import org.astravia.android.resources.files_retry

private fun localTime(at: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))

private fun scheduleState(value: String) = when (value) {
    "active" -> Res.string.cloud_schedule_active
    "running" -> Res.string.cloud_run_running
    "completed" -> Res.string.cloud_schedule_completed
    else -> Res.string.cloud_schedule_paused
}

private fun runStatus(status: String) = when (status) {
    "stale" -> Res.string.cloud_schedule_stale
    "unavailable" -> Res.string.cloud_schedule_unavailable
    "interrupted" -> Res.string.cloud_schedule_interrupted
    "busy" -> Res.string.cloud_schedule_busy
    else -> scriptStatus(status)
}

@Composable
internal fun CloudSchedulesDialog(
    schedules: CloudSchedules, space: String, initial: CloudSchedule? = null, onDismiss: () -> Unit,
    alerts: (@Composable () -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf(listOfNotNull(initial)) }
    var selected by remember { mutableStateOf(initial?.id) }
    var history by remember { mutableStateOf<List<CloudScheduleRun>>(emptyList()) }
    var output by remember { mutableStateOf<CloudScheduleRun?>(null) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var editing by remember(schedules.enabled) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val task = rows.find { it.id == selected }
    val record = output

    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                problem = if (output != null) Res.string.cloud_schedule_mark_failed else error.scheduleProblem()
            } finally {
                busy = false
            }
        }
    }
    fun refresh() = perform {
        rows = schedules.list()
        if (rows.none { it.id == selected }) selected = null
        selected?.let { id -> history = schedules.runs(id) }
    }
    fun saved(item: CloudSchedule) {
        rows = rows.map { if (it.id == item.id) item else it }
        editing = false
        problem = null
    }
    fun read(run: CloudScheduleRun) {
        output = run
        if (!run.unread) return
        perform {
            schedules.markRead(run)
            val read = run.copy(unread = false)
            if (output?.id == run.id) output = read
            history = history.map { if (it.id == run.id) read else it }
            rows = rows.map { if (it.id == run.scheduleId) it.copy(unread = (it.unread - 1).coerceAtLeast(0)) else it }
        }
    }
    fun back() {
        problem = null
        when {
            output != null -> output = null
            selected != null -> { selected = null; history = emptyList() }
            else -> onDismiss()
        }
    }

    val owner = LocalLifecycleOwner.current
    val reload by rememberUpdatedState {
        if (!editing && !deleting && output == null) refresh()
    }
    LaunchedEffect(owner, schedules) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                reload()
                delay(30_000)
            }
        }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::back, modifier = Modifier.testTag("cloud.schedule.back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(Res.string.cloud_files_back))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(task?.name ?: stringResource(Res.string.cloud_schedule_title), style = MaterialTheme.typography.titleMedium)
                        Text(space, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                    if (record == null) IconButton(onClick = ::refresh, enabled = !busy, modifier = Modifier.testTag("cloud.schedule.refresh")) {
                        Icon(Icons.Outlined.Refresh, stringResource(Res.string.cloud_files_refresh))
                    }
                }
                if (!schedules.enabled) Text(stringResource(Res.string.cloud_schedule_disabled), Modifier.testTag("cloud.schedule.disabled"))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let {
                    Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("cloud.schedule.problem"))
                    if (record?.unread == true) TextButton(onClick = { read(record) }, modifier = Modifier.testTag("cloud.schedule.retry")) {
                        Text(stringResource(Res.string.files_retry))
                    }
                }
                key(task?.id, record?.id) {
                    LazyColumn(Modifier.testTag("cloud.schedule.list"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when {
                            record != null -> scheduleOutput(record)
                            task != null -> {
                                item {
                                    ScheduleControls(task, enabled = schedules.enabled, busy = busy,
                                        pause = { perform { saved(schedules.update(task, null)) } },
                                        edit = { editing = true }, remove = { deleting = true })
                                }
                                item { Text(stringResource(Res.string.cloud_schedule_history), style = MaterialTheme.typography.titleSmall) }
                                if (!busy && problem == null && history.isEmpty()) item { Text(stringResource(Res.string.cloud_schedule_no_runs)) }
                                items(history, key = { it.id }) { run ->
                                    Column(Modifier.fillMaxWidth().testTag("cloud.schedule.run." + run.id)
                                        .clickable(enabled = !busy) { read(run) }.padding(vertical = 8.dp)) {
                                        Text(stringResource(runStatus(run.status)), style = MaterialTheme.typography.titleSmall)
                                        Text(localTime(run.dueAt), style = MaterialTheme.typography.bodySmall)
                                        ScheduleUnread(if (run.unread) 1 else 0, Modifier.testTag("cloud.schedule.newrun." + run.id))
                                    }
                                }
                                item {
                                    HorizontalDivider()
                                    Text(stringResource(Res.string.cloud_schedule_inputs), style = MaterialTheme.typography.titleSmall)
                                    task.files.forEach { Text(stringResource(Res.string.cloud_run_file, it.path, it.revision)) }
                                    Text(task.stdin.ifEmpty { stringResource(Res.string.cloud_run_input_none) })
                                }
                            }
                            else -> {
                                if (alerts != null) item { alerts() }
                                if (!busy && problem == null && rows.isEmpty()) item {
                                    Text(stringResource(if (schedules.enabled) Res.string.cloud_schedule_empty else Res.string.cloud_schedule_no_items),
                                        modifier = Modifier.testTag("cloud.schedule.empty"))
                                }
                                items(rows, key = { it.id }) { row ->
                                    Column(Modifier.fillMaxWidth().testTag("cloud.schedule.item." + row.id).clickable(enabled = !busy) {
                                        selected = row.id
                                        history = emptyList()
                                        perform { history = schedules.runs(row.id) }
                                    }.padding(vertical = 8.dp)) {
                                        Text(row.name, style = MaterialTheme.typography.titleSmall)
                                        ScheduleInfo(row)
                                        ScheduleUnread(row.unread, Modifier.testTag("cloud.schedule.badge." + row.id))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (editing && task != null) ScheduleEditor(
            title = scheduleAction(task.state), confirm = scheduleAction(task.state), initial = task.nextAt,
            onDone = ::saved, onDismiss = { editing = false }, save = { schedules.update(task, it) },
        ) {
            Text(task.name)
            ScheduleInfo(task)
        }
        if (deleting && task != null) AlertDialog(
            onDismissRequest = { deleting = false },
            text = { Text(stringResource(Res.string.cloud_schedule_remove, task.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    perform {
                        schedules.delete(task)
                        rows = rows.filterNot { it.id == task.id }
                        selected = null
                        history = emptyList()
                    }
                }, modifier = Modifier.testTag("cloud.schedule.remove")) { Text(stringResource(Res.string.cloud_files_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }, modifier = Modifier.testTag("cloud.schedule.cancel")) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun ScheduleInfo(task: CloudSchedule) {
    Text(stringResource(Res.string.cloud_run_file, task.path, task.fileRevision), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(scheduleState(task.state)) + " · " + stringResource(scheduleCycle(task.cycle)),
        Modifier.testTag("cloud.schedule.state." + task.state), color = MaterialTheme.colorScheme.primary)
    if (task.state == "running") Text(stringResource(Res.string.cloud_schedule_started, localTime(task.startedAt)))
    else Text(stringResource(if (task.state == "active") Res.string.cloud_schedule_next else Res.string.cloud_schedule_due,
        localTime(task.nextAt)), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ScheduleControls(task: CloudSchedule, enabled: Boolean, busy: Boolean, pause: () -> Unit, edit: () -> Unit, remove: () -> Unit) {
    ScheduleInfo(task)
    if (task.state == "running") return
    Row {
        if (task.state == "active") TextButton(onClick = pause, enabled = !busy, modifier = Modifier.testTag("cloud.schedule.pause")) {
            Text(stringResource(Res.string.cloud_schedule_pause))
        }
        if (enabled) TextButton(onClick = edit, enabled = !busy, modifier = Modifier.testTag("cloud.schedule.edit")) {
            Text(stringResource(scheduleAction(task.state)))
        }
        TextButton(onClick = remove, enabled = !busy, modifier = Modifier.testTag("cloud.schedule.delete")) {
            Text(stringResource(Res.string.cloud_files_delete), color = MaterialTheme.colorScheme.error)
        }
    }
}

internal fun LazyListScope.scheduleOutput(record: CloudScheduleRun) {
    item {
        Text(stringResource(Res.string.cloud_schedule_due, localTime(record.dueAt)))
        if (record.startedAt > 0) Text(stringResource(Res.string.cloud_schedule_started, localTime(record.startedAt)))
        Text(stringResource(Res.string.cloud_run_status, stringResource(runStatus(record.status)), record.durationMs),
            Modifier.testTag("cloud.schedule.status"), style = MaterialTheme.typography.titleSmall)
        if (record.truncated) Text(stringResource(Res.string.cloud_run_cut), Modifier.testTag("cloud.schedule.truncated"))
    }
    outputSection("stdout", Res.string.cloud_run_stdout, record.stdout)
    outputSection("stderr", Res.string.cloud_run_stderr, record.stderr)
}
