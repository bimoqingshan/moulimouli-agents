package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import org.astravia.android.domain.remote.RemoteAutomationHistory
import kotlinx.coroutines.launch
import org.astravia.android.domain.work.AutomationHistoryList
import org.astravia.android.domain.work.AutomationHistorySource
import org.astravia.android.resources.Res
import org.astravia.android.resources.task_scope_history_title
import org.astravia.android.resources.task_scope_history_hint
import org.astravia.android.resources.task_run_duration
import org.astravia.android.resources.task_run_milliseconds
import org.astravia.android.resources.task_run_seconds
import org.astravia.android.resources.task_run_minutes
import org.astravia.android.resources.task_run_last_missed
import org.astravia.android.resources.task_run_delivery_failed
import org.astravia.android.resources.automations_running
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.files_refresh
import org.astravia.android.resources.scheduled_aborted
import org.astravia.android.resources.scheduled_check_failed
import org.astravia.android.resources.scheduled_failed
import org.astravia.android.resources.scheduled_history
import org.astravia.android.resources.scheduled_history_failed
import org.astravia.android.resources.scheduled_missed
import org.astravia.android.resources.scheduled_missed_count
import org.astravia.android.resources.scheduled_more
import org.astravia.android.resources.scheduled_no_history
import org.astravia.android.resources.scheduled_offline
import org.astravia.android.resources.scheduled_open_session
import org.astravia.android.resources.scheduled_prior
import org.astravia.android.resources.scheduled_skipped
import org.astravia.android.resources.scheduled_sleep
import org.astravia.android.resources.scheduled_success
import org.astravia.android.resources.scheduled_unknown
import org.astravia.android.ui.design.AstraviaSheet
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun automationStatus(status: String): String =
    stringResource(
        when (status) {
            "running" -> Res.string.automations_running
            "success" -> Res.string.scheduled_success
            "failed" -> Res.string.scheduled_failed
            "skipped" -> Res.string.scheduled_skipped
            "missed" -> Res.string.scheduled_missed
            "aborted" -> Res.string.scheduled_aborted
            else -> Res.string.scheduled_unknown
        },
    )

@Composable
private fun elapsed(ms: Long): String {
    if (ms < 1000) return "$ms ${stringResource(Res.string.task_run_milliseconds)}"
    val tenths = (ms + 50) / 100
    val secondsLabel = stringResource(Res.string.task_run_seconds)
    if (tenths < 600) return "${NumberFormat.getNumberInstance().format(tenths / 10.0)} $secondsLabel"
    val seconds = (ms + 500) / 1000
    return "${seconds / 60} ${stringResource(Res.string.task_run_minutes)} ${seconds % 60} $secondsLabel"
}

@Composable
internal fun AutomationHistorySheet(
    source: AutomationHistorySource,
    title: String,
    change: Long?,
    load: suspend (AutomationHistorySource, String?) -> RemoteAutomationHistory?,
    onOpenSession: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val history = remember(source) { AutomationHistoryList() }
    val state by history.state.collectAsState()
    val read by rememberUpdatedState(load)
    val scope = rememberCoroutineScope()
    fun fetch(older: Boolean = false) {
        scope.launch { history.load(older) { before -> read(source, before) } }
    }
    LaunchedEffect(source, change) {
        if (change != null) fetch()
    }
    val project = source is AutomationHistorySource.Project
    val heading = if (project) Res.string.task_scope_history_title else Res.string.scheduled_history
    AstraviaSheet(onDismiss = onDismiss, expanded = true, title = stringResource(heading)) {
        LazyColumn(Modifier.fillMaxWidth().testTag("auto.historyRows").padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (project) Text(stringResource(Res.string.task_scope_history_hint), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { fetch() }, enabled = change != null && !state.loading) {
                    Text(stringResource(Res.string.files_refresh))
                }
            }
            items(state.records, key = { it.id }) { run ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    run.taskName?.let { name ->
                        Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("auto.historyTask.${run.id}"))
                    }
                    Text(automationStatus(run.status), style = MaterialTheme.typography.titleSmall)
                    val dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    Text(dates.format(Date(run.startedAt)))
                    run.durationMs?.let { duration ->
                        Text(
                            "${stringResource(Res.string.task_run_duration)} · ${elapsed(duration)}",
                            modifier = Modifier.testTag("auto.elapsed.${run.id}"),
                        )
                    }
                    val reason = when (run.reason) {
                        "previous-running" -> Res.string.scheduled_prior
                        "precheck-failed" -> Res.string.scheduled_check_failed
                        "system-sleep" -> Res.string.scheduled_sleep
                        "app-not-running" -> Res.string.scheduled_offline
                        else -> null
                    }
                    if (reason != null) Text(stringResource(reason))
                    run.missedCount?.takeIf { it > 1 }?.let { count ->
                        Text(stringResource(Res.string.scheduled_missed_count, count))
                        run.missedUntil?.let { until ->
                            Text(
                                "${stringResource(Res.string.task_run_last_missed)} · ${dates.format(Date(until))}",
                                modifier = Modifier.testTag("auto.lastMissed.${run.id}"),
                            )
                        }
                    }
                    if (run.notificationFailed) {
                        Text(
                            stringResource(Res.string.task_run_delivery_failed),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("auto.delivery.${run.id}"),
                        )
                    }
                    run.error?.let { SelectionContainer { Text(it, color = MaterialTheme.colorScheme.error) } }
                    run.preview?.let { SelectionContainer { Text(it) } }
                    run.sessionId?.let { id ->
                        TextButton(onClick = { onOpenSession(id) }, modifier = Modifier.testTag("auto.open.${run.id}")) {
                            Text(stringResource(Res.string.scheduled_open_session))
                        }
                    }
                }
            }
            item {
                when {
                    state.loading -> CircularProgressIndicator()
                    state.failed -> {
                        Text(stringResource(Res.string.scheduled_history_failed), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { fetch(state.retryOlder) }, enabled = change != null) { Text(stringResource(Res.string.files_retry)) }
                    }
                    state.hasMore -> TextButton(
                        onClick = { fetch(older = true) }, enabled = change != null,
                        modifier = Modifier.testTag("auto.moreHistory"),
                    ) { Text(stringResource(Res.string.scheduled_more)) }
                    state.records.isEmpty() -> Text(stringResource(Res.string.scheduled_no_history))
                }
            }
        }
    }
}
