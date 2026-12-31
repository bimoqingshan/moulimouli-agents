package org.astravia.android.ui.cloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudRunResult
import org.astravia.android.domain.cloud.CloudSchedule
import org.astravia.android.domain.cloud.CloudSchedules
import org.astravia.android.resources.cloud_schedule_new
import org.astravia.android.domain.cloud.CloudWorkspaceFile
import org.astravia.android.domain.cloud.CloudWorkspaceRunner
import org.astravia.android.domain.cloud.WORKSPACE_MAX_INPUTS
import org.astravia.android.domain.cloud.validWorkspaceStdin
import org.astravia.android.domain.cloud.validWorkspaceText
import org.astravia.android.domain.work.FileText
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_files_back
import org.astravia.android.resources.cloud_run_auth
import org.astravia.android.resources.cloud_run_busy
import org.astravia.android.resources.cloud_run_compile
import org.astravia.android.resources.cloud_run_confirm
import org.astravia.android.resources.cloud_run_cut
import org.astravia.android.resources.cloud_run_empty
import org.astravia.android.resources.cloud_run_examples
import org.astravia.android.resources.cloud_run_failed
import org.astravia.android.resources.cloud_run_file
import org.astravia.android.resources.cloud_run_input_none
import org.astravia.android.resources.cloud_run_inputs
import org.astravia.android.resources.cloud_run_invalid
import org.astravia.android.resources.cloud_run_limit
import org.astravia.android.resources.cloud_run_memory
import org.astravia.android.resources.cloud_run_no_files
import org.astravia.android.resources.cloud_run_nul
import org.astravia.android.resources.cloud_run_ok
import org.astravia.android.resources.cloud_run_reload
import org.astravia.android.resources.cloud_run_repeat
import org.astravia.android.resources.cloud_run_rules
import org.astravia.android.resources.cloud_run_running
import org.astravia.android.resources.cloud_run_runtime
import org.astravia.android.resources.cloud_run_save
import org.astravia.android.resources.cloud_run_stale
import org.astravia.android.resources.cloud_run_start
import org.astravia.android.resources.cloud_run_status
import org.astravia.android.resources.cloud_run_stderr
import org.astravia.android.resources.cloud_run_stdin
import org.astravia.android.resources.cloud_run_stdout
import org.astravia.android.resources.cloud_run_stop
import org.astravia.android.resources.cloud_run_stopped
import org.astravia.android.resources.cloud_run_timeout
import org.astravia.android.resources.cloud_run_title
import org.astravia.android.resources.cloud_run_unavailable

private fun Exception.runProblem() = when ((this as? CloudApiException)?.statusCode) {
    400, 413 -> Res.string.cloud_run_invalid
    401 -> Res.string.cloud_run_auth
    404, 409 -> Res.string.cloud_run_stale
    429 -> Res.string.cloud_run_busy
    503 -> Res.string.cloud_run_unavailable
    else -> Res.string.cloud_run_failed
}

@Composable
internal fun CloudWorkspaceRunDialog(
    runner: CloudWorkspaceRunner, script: CloudWorkspaceFile, files: List<CloudWorkspaceFile>,
    onSave: (String) -> Unit, onRefresh: () -> Unit, onDismiss: () -> Unit, schedules: CloudSchedules? = null,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val candidates = remember(files, script) {
        files.filter { it.isText && it.workspaceId == script.workspaceId && it.id != script.id }.sortedBy { it.path }
    }
    var input by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<List<CloudWorkspaceFile>>(emptyList()) }
    var scheduling by remember(schedules?.enabled) { mutableStateOf(false) }
    var created by remember(schedules != null) { mutableStateOf<CloudSchedule?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var result by remember { mutableStateOf<CloudRunResult?>(null) }
    var stopped by remember { mutableStateOf(false) }
    val valid = validWorkspaceStdin(input)
    val running = task != null
    val stale = problem == Res.string.cloud_run_stale
    fun clearOutput() {
        result = null
        problem = null
        stopped = false
    }
    fun stop() {
        task?.cancel()
        task = null
        stopped = true
    }
    fun leave() {
        stop()
        onDismiss()
    }
    fun start() {
        confirming = false
        clearOutput()
        val stdin = input
        val inputs = selected
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val received = runner.run(script, stdin, inputs)
                ensureActive()
                result = received
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                ensureActive()
                problem = error.runProblem()
            } finally {
                if (task === coroutineContext[Job]) task = null
            }
        }
        task = job
        job.start()
    }
    Dialog(onDismissRequest = ::leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            val focus = LocalFocusManager.current
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::leave, modifier = Modifier.testTag("cloud.run.back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(Res.string.cloud_files_back))
                    }
                    Text(stringResource(Res.string.cloud_run_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (running) TextButton(onClick = ::stop, modifier = Modifier.testTag("cloud.run.stop")) {
                        Text(stringResource(Res.string.cloud_run_stop))
                    } else if (!stale) Button(onClick = { focus.clearFocus(); confirming = true }, enabled = valid,
                        modifier = Modifier.testTag("cloud.run.start")) {
                        Text(stringResource(if (result == null && !stopped) Res.string.cloud_run_start else Res.string.cloud_run_repeat))
                    }
                }
                Text(stringResource(Res.string.cloud_run_file, script.path, script.revision),
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("cloud.run.version"))
                if (running) Text(stringResource(Res.string.cloud_run_running), Modifier.testTag("cloud.run.running"))
                if (stopped) Text(stringResource(Res.string.cloud_run_stopped), Modifier.testTag("cloud.run.stopped"))
                problem?.let { Text(stringResource(it), Modifier.testTag("cloud.run.problem"), color = MaterialTheme.colorScheme.error) }
                if (stale) TextButton(onClick = onRefresh, modifier = Modifier.testTag("cloud.run.refresh")) {
                    Text(stringResource(Res.string.cloud_run_reload))
                }
                val output = result
                LaunchedEffect(output) { if (output != null) listState.scrollToItem(0) }
                LazyColumn(Modifier.testTag("cloud.run.list"), state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (output != null) runOutput(output, onSave)
                    if (schedules?.enabled == true && !stale) item {
                        TextButton(onClick = { focus.clearFocus(); scheduling = true }, enabled = valid && !running,
                            modifier = Modifier.testTag("cloud.schedule.new")) { Text(stringResource(Res.string.cloud_schedule_new)) }
                    }
                    item {
                        Text(stringResource(Res.string.cloud_run_rules), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(Res.string.cloud_run_examples), style = MaterialTheme.typography.bodySmall)
                    }
                    item {
                        OutlinedTextField(input, onValueChange = { input = it; clearOutput() },
                            enabled = !running && !stale, minLines = 2, maxLines = 5, isError = !valid,
                            modifier = Modifier.fillMaxWidth().testTag("cloud.run.stdin"),
                            label = { Text(stringResource(Res.string.cloud_run_stdin)) },
                            supportingText = { Text(stringResource(Res.string.cloud_run_limit, input.encodeToByteArray().size)) })
                    }
                    item {
                        Text(stringResource(Res.string.cloud_run_inputs, selected.size), style = MaterialTheme.typography.titleSmall)
                        if (candidates.isEmpty()) Text(stringResource(Res.string.cloud_run_no_files))
                    }
                    items(candidates, key = { it.id }) { file ->
                        val checked = file in selected
                        val enabled = !running && !stale && (checked || selected.size < WORKSPACE_MAX_INPUTS)
                        Row(
                            Modifier.fillMaxWidth().testTag("cloud.run.input." + file.id)
                                .toggleable(value = checked, enabled = enabled, role = Role.Checkbox) {
                                    selected = if (it) selected + file else selected - file
                                    clearOutput()
                                }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked, onCheckedChange = null, enabled = enabled)
                            Text(stringResource(Res.string.cloud_run_file, file.path, file.revision), Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        }
        if (schedules != null) {
            if (scheduling) CreateSchedule(schedules, script, input, selected,
                onDone = { created = it; scheduling = false }, onDismiss = { scheduling = false })
            created?.let { CloudSchedulesDialog(schedules, script.path, initial = it, onDismiss = { created = null }) }
        }
        if (confirming) AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(Res.string.cloud_run_confirm)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.cloud_run_file, script.path, script.revision), Modifier.testTag("cloud.run.confirm.version"))
                    Text(stringResource(Res.string.cloud_run_rules))
                    Text(stringResource(Res.string.cloud_run_inputs, selected.size))
                    selected.forEach { file -> Text(stringResource(Res.string.cloud_run_file, file.path, file.revision)) }
                    Text(stringResource(if (input.isEmpty()) Res.string.cloud_run_input_none else Res.string.cloud_run_stdin))
                    if (input.isNotEmpty()) Text(input, Modifier.testTag("cloud.run.confirm.stdin"), fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = { TextButton(onClick = ::start, modifier = Modifier.testTag("cloud.run.confirm")) {
                Text(stringResource(Res.string.cloud_run_start))
            } },
            dismissButton = { TextButton(onClick = { confirming = false }, modifier = Modifier.testTag("cloud.run.cancel")) {
                Text(stringResource(Res.string.cancel))
            } },
        )
    }
}

internal fun scriptStatus(value: String) = when (value) {
    "ok" -> Res.string.cloud_run_ok
    "compile_error" -> Res.string.cloud_run_compile
    "runtime_error" -> Res.string.cloud_run_runtime
    "timeout" -> Res.string.cloud_run_timeout
    else -> Res.string.cloud_run_memory
}

private fun LazyListScope.runOutput(result: CloudRunResult, onSave: (String) -> Unit) {
    item {
        val status = scriptStatus(result.status)
        Text(stringResource(Res.string.cloud_run_status, stringResource(status), result.durationMs),
            Modifier.testTag("cloud.run.status"), style = MaterialTheme.typography.titleSmall)
        if (result.truncated) Text(stringResource(Res.string.cloud_run_cut), Modifier.testTag("cloud.run.truncated"))
        if (result.stdout.isNotEmpty()) {
            if (validWorkspaceText(result.stdout)) {
                TextButton(onClick = { onSave(result.stdout) }, modifier = Modifier.testTag("cloud.run.save")) {
                    Text(stringResource(Res.string.cloud_run_save))
                }
            } else Text(stringResource(Res.string.cloud_run_nul), Modifier.testTag("cloud.run.nul"))
        }
    }
    outputSection("stdout", Res.string.cloud_run_stdout, result.stdout)
    outputSection("stderr", Res.string.cloud_run_stderr, result.stderr)
    item { HorizontalDivider() }
}

internal fun LazyListScope.outputSection(tag: String, title: StringResource, value: String) {
    item { Text(stringResource(title), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
    items(FileText.chunks(value)) { chunk ->
        SelectionContainer {
            Text(if (value.isEmpty()) stringResource(Res.string.cloud_run_empty) else chunk,
                Modifier.testTag("cloud.run." + tag), fontFamily = FontFamily.Monospace)
        }
    }
}

