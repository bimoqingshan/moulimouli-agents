package org.astravia.android.ui.cloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.astravia.android.core.nowEpochMs
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudSchedule
import org.astravia.android.domain.cloud.CloudSchedules
import org.astravia.android.domain.cloud.CloudWorkspaceFile
import org.astravia.android.domain.cloud.scheduleCycles
import org.astravia.android.domain.cloud.validScheduleName
import org.astravia.android.domain.work.AutomationDate
import org.astravia.android.ui.settings.AutomationDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_run_auth
import org.astravia.android.resources.cloud_run_busy
import org.astravia.android.resources.cloud_run_file
import org.astravia.android.resources.cloud_run_input_none
import org.astravia.android.resources.cloud_run_stdin
import org.astravia.android.resources.cloud_run_unavailable
import org.astravia.android.resources.cloud_schedule_again
import org.astravia.android.resources.cloud_schedule_change
import org.astravia.android.resources.cloud_schedule_confirm
import org.astravia.android.resources.cloud_schedule_conflict
import org.astravia.android.resources.cloud_schedule_create
import org.astravia.android.resources.cloud_schedule_daily
import org.astravia.android.resources.cloud_schedule_error
import org.astravia.android.resources.cloud_schedule_invalid
import org.astravia.android.resources.cloud_schedule_limit
import org.astravia.android.resources.cloud_schedule_name
import org.astravia.android.resources.cloud_schedule_new
import org.astravia.android.resources.cloud_schedule_not_future
import org.astravia.android.resources.cloud_schedule_once
import org.astravia.android.resources.cloud_schedule_resume
import org.astravia.android.resources.cloud_schedule_time
import org.astravia.android.resources.cloud_schedule_weekly

internal fun Exception.scheduleProblem(): StringResource {
    val error = this as? CloudApiException
    return when {
        error?.code == 40906 -> Res.string.cloud_schedule_limit
        error?.statusCode == 400 -> Res.string.cloud_schedule_invalid
        error?.statusCode == 401 -> Res.string.cloud_run_auth
        error?.statusCode == 404 || error?.statusCode == 409 -> Res.string.cloud_schedule_conflict
        error?.statusCode == 429 -> Res.string.cloud_run_busy
        error?.statusCode == 503 -> Res.string.cloud_run_unavailable
        else -> Res.string.cloud_schedule_error
    }
}

internal fun scheduleCycle(cycle: String) = when (cycle) {
    "once" -> Res.string.cloud_schedule_once
    "daily" -> Res.string.cloud_schedule_daily
    else -> Res.string.cloud_schedule_weekly
}

internal fun scheduleAction(state: String) = when (state) {
    "paused" -> Res.string.cloud_schedule_resume
    "completed" -> Res.string.cloud_schedule_again
    else -> Res.string.cloud_schedule_change
}

@Composable
internal fun CreateSchedule(
    schedules: CloudSchedules, script: CloudWorkspaceFile, stdin: String, inputs: List<CloudWorkspaceFile>,
    onDone: (CloudSchedule) -> Unit, onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(script.name.substringBeforeLast('.').takeIf(::validScheduleName).orEmpty()) }
    var cycle by remember { mutableStateOf("once") }
    ScheduleEditor(
        title = Res.string.cloud_schedule_new, confirm = Res.string.cloud_schedule_create,
        valid = validScheduleName(name), onDone = onDone, onDismiss = onDismiss,
        save = { schedules.create(name, script, stdin, inputs, cycle, it) },
    ) {
        OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.cloud_schedule_name)) },
            singleLine = true, isError = name.isNotEmpty() && !validScheduleName(name), modifier = Modifier.testTag("cloud.schedule.name"))
        for (option in scheduleCycles) {
            Row(Modifier.fillMaxWidth().testTag("cloud.schedule." + option)
                .selectable(cycle == option, role = Role.RadioButton) { cycle = option },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RadioButton(selected = cycle == option, onClick = null)
                Text(stringResource(scheduleCycle(option)))
            }
        }
        Text(stringResource(Res.string.cloud_run_file, script.path, script.revision))
        inputs.forEach { Text(stringResource(Res.string.cloud_run_file, it.path, it.revision)) }
        if (stdin.isNotEmpty()) {
            Text(stringResource(Res.string.cloud_run_stdin))
            Text(stdin, Modifier.testTag("cloud.schedule.stdin"))
        } else Text(stringResource(Res.string.cloud_run_input_none))
    }
}

@Composable
internal fun ScheduleEditor(
    title: StringResource, confirm: StringResource, valid: Boolean = true, initial: Long = 0,
    onDone: (CloudSchedule) -> Unit, onDismiss: () -> Unit,
    save: suspend (Long) -> CloudSchedule, content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var due by remember { mutableStateOf(AutomationDate.from(initial.takeIf { it > nowEpochMs() + 60_000 } ?: (nowEpochMs() + 3_600_000))) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun submit() {
        val time = due.instant()
        if (time == null || time <= nowEpochMs()) {
            problem = Res.string.cloud_schedule_not_future
            return
        }
        saving = true
        problem = null
        scope.launch {
            try {
                val saved = save(time)
                ensureActive()
                onDone(saved)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                problem = error.scheduleProblem()
            } finally {
                saving = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.cloud_schedule_confirm), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.cloud_schedule_time))
                AutomationDateTime(due) { due = it; problem = null }
                content()
            }
        },
        confirmButton = {
            Column {
                problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("cloud.schedule.problem")) }
                TextButton(onClick = ::submit, enabled = !saving && valid,
                    modifier = Modifier.testTag("cloud.schedule.confirm")) { Text(stringResource(confirm)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.testTag("cloud.schedule.cancel")) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}
