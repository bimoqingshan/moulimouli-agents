package org.astravia.android.ui.work

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.SessionDiagnostics
import org.astravia.android.domain.remote.WorkflowSummary
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.resources.Res
import org.astravia.android.resources.diagnostics_queued
import org.astravia.android.resources.diagnostics_running
import org.astravia.android.resources.diagnostics_completed
import org.astravia.android.resources.diagnostics_interrupted
import org.astravia.android.resources.diagnostics_normal_stop
import org.astravia.android.resources.diagnostics_length
import org.astravia.android.resources.diagnostics_tool_use
import org.astravia.android.resources.diagnostics_aborted
import org.astravia.android.resources.close
import org.astravia.android.resources.diagnostics_all
import org.astravia.android.resources.diagnostics_cache
import org.astravia.android.resources.diagnostics_done
import org.astravia.android.resources.diagnostics_duration
import org.astravia.android.resources.diagnostics_empty
import org.astravia.android.resources.diagnostics_error
import org.astravia.android.resources.diagnostics_failed
import org.astravia.android.resources.diagnostics_loading
import org.astravia.android.resources.diagnostics_note
import org.astravia.android.resources.diagnostics_ok
import org.astravia.android.resources.diagnostics_pending
import org.astravia.android.resources.diagnostics_reason
import org.astravia.android.resources.diagnostics_requests
import org.astravia.android.resources.diagnostics_stop_failed
import org.astravia.android.resources.diagnostics_stop_message
import org.astravia.android.resources.diagnostics_stop_title
import org.astravia.android.resources.diagnostics_title
import org.astravia.android.resources.diagnostics_tokens
import org.astravia.android.resources.diagnostics_tools
import org.astravia.android.resources.diagnostics_total
import org.astravia.android.resources.diagnostics_unavailable
import org.astravia.android.resources.diagnostics_workflows
import org.astravia.android.resources.panel_tasks_stop
import org.astravia.android.resources.project_tools_refresh
import org.jetbrains.compose.resources.stringResource

private val workflowLabels = mapOf(
    "queued" to Res.string.diagnostics_queued,
    "pending" to Res.string.diagnostics_pending,
    "running" to Res.string.diagnostics_running,
    "completed" to Res.string.diagnostics_completed,
    "failed" to Res.string.diagnostics_error,
    "interrupted" to Res.string.diagnostics_interrupted,
)
private val stopLabels = mapOf(
    "stop" to Res.string.diagnostics_normal_stop,
    "length" to Res.string.diagnostics_length,
    "toolUse" to Res.string.diagnostics_tool_use,
    "error" to Res.string.diagnostics_error,
    "aborted" to Res.string.diagnostics_aborted,
)

private val toolFilters = mapOf(
    "all" to Res.string.diagnostics_all,
    "pending" to Res.string.diagnostics_pending,
    "ok" to Res.string.diagnostics_ok,
    "error" to Res.string.diagnostics_error,
)

@Composable
internal fun SessionDiagnosticsDialog(
    id: String, actions: WorkActions, activity: SessionActivityActions?, onDismiss: () -> Unit,
) {
    var refresh by remember { mutableIntStateOf(0) }
    var rows by remember(refresh) { mutableStateOf<SessionDiagnostics?>(null) }
    var loading by remember(refresh) { mutableStateOf(true) }
    var tab by remember { mutableStateOf("requests") }
    var filter by remember { mutableStateOf("all") }
    var stopping by remember { mutableStateOf<WorkflowSummary?>(null) }
    var stopFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh) {
        rows = actions.diagnostics(id)
        loading = false
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth().fillMaxHeight(.92f).padding(12.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.diagnostics_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { stopFailed = false; refresh++ }, enabled = !loading,
                        modifier = Modifier.testTag("diagnostics.refresh")) { Text(stringResource(Res.string.project_tools_refresh)) }
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("diagnostics.close")) { Text(stringResource(Res.string.close)) }
                }
                val data = rows
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(Res.string.diagnostics_loading))
                } else if (data == null) {
                    Text(stringResource(Res.string.diagnostics_failed), Modifier.testTag("diagnostics.failed"))
                } else {
                    Text(stringResource(Res.string.diagnostics_note), style = MaterialTheme.typography.bodySmall)
                    val tabs = listOf(
                        Triple("requests", Res.string.diagnostics_requests, data.requestCount),
                        Triple("tools", Res.string.diagnostics_tools, data.toolCount),
                        Triple("workflows", Res.string.diagnostics_workflows, data.workflowCount),
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tabs.forEach { (value, label, count) ->
                            FilterChip(
                                selected = tab == value, onClick = { tab = value },
                                label = { Text(stringResource(label) + " · " + count) },
                                modifier = Modifier.testTag("diagnostics.$value"),
                            )
                        }
                    }
                    if (tab == "tools") {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            toolFilters.forEach { (value, label) ->
                                FilterChip(
                                    selected = filter == value, onClick = { filter = value },
                                    label = { Text(stringResource(label)) }, modifier = Modifier.testTag("diagnostics.filter.$value"),
                                )
                            }
                        }
                    }
                    if (stopFailed) Text(stringResource(Res.string.diagnostics_stop_failed), color = MaterialTheme.colorScheme.error)
                    key(tab, filter) {
                        DiagnosticsRows(data, tab, filter, activity != null) { stopping = it }
                    }
                }
            }
        }
    }
    stopping?.let { item ->
        if (activity != null) AstraviaConfirmDialog(
            title = stringResource(Res.string.diagnostics_stop_title),
            message = stringResource(Res.string.diagnostics_stop_message, item.title),
            confirmLabel = stringResource(Res.string.panel_tasks_stop),
            onDismiss = { stopping = null },
            onConfirm = {
                stopping = null
                loading = true
                scope.launch {
                    stopFailed = !activity.runSessionActivityAction(id, "interrupt_subagent", item.id, null)
                    refresh++
                }
            },
        )
    }
}

@Composable
private fun DiagnosticsRows(
    data: SessionDiagnostics, tab: String, filter: String, canStop: Boolean, stop: (WorkflowSummary) -> Unit,
) {
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    val tools = data.tools.filter { filter == "all" || it.status == filter }
    val unavailable = tab == "workflows" && !data.workflowsAvailable
    val empty = when (tab) {
        "requests" -> data.requests.isEmpty()
        "tools" -> tools.isEmpty()
        else -> data.workflows.isEmpty()
    }
    if (empty || unavailable) {
        Text(stringResource(if (unavailable) Res.string.diagnostics_unavailable else Res.string.diagnostics_empty),
            Modifier.testTag("diagnostics.empty"))
        return
    }
    LazyColumn(Modifier.fillMaxWidth().testTag("diagnostics.rows"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (tab) {
            "requests" -> items(data.requests) { request ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(request.provider + " · " + request.model, style = MaterialTheme.typography.titleMedium)
                        Text(time.format(Date(request.at)), style = MaterialTheme.typography.labelSmall)
                        Text(stringResource(Res.string.diagnostics_tokens, request.inputTokens, request.outputTokens))
                        Text(stringResource(Res.string.diagnostics_cache, request.cacheRead, request.cacheWrite))
                        val reason = stopLabels[request.stopReason]?.let { stringResource(it) } ?: request.stopReason
                        Text(stringResource(Res.string.diagnostics_reason, reason))
                    }
                }
            }
            "tools" -> items(tools) { tool ->
                Card(Modifier.fillMaxWidth().testTag("diagnostics.tool." + tool.id)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(tool.name + " · " + stringResource(toolFilters.getValue(tool.status)), style = MaterialTheme.typography.titleMedium)
                        Text(time.format(Date(tool.at)), style = MaterialTheme.typography.labelSmall)
                        tool.durationMs?.let { Text(stringResource(Res.string.diagnostics_duration, it)) }
                    }
                }
            }
            else -> items(data.workflows) { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                        Text(workflowLabels[item.status]?.let { stringResource(it) } ?: item.status)
                        val done = item.done
                        val total = item.total
                        when {
                            done != null && total != null -> Text("$done / $total")
                            done != null -> Text(stringResource(Res.string.diagnostics_done, done))
                            total != null -> Text(stringResource(Res.string.diagnostics_total, total))
                        }
                        if (item.status == "running" && canStop) {
                            TextButton(onClick = { stop(item) }, modifier = Modifier.testTag("diagnostics.stop." + item.id)) {
                                Text(stringResource(Res.string.panel_tasks_stop))
                            }
                        }
                    }
                }
            }
        }
    }
}
