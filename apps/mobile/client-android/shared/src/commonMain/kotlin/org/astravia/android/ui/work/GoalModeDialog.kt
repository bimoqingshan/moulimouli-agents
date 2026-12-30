package org.astravia.android.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.GoalAction
import org.astravia.android.domain.remote.GoalReason
import org.astravia.android.domain.remote.GoalResult
import org.astravia.android.domain.remote.GoalSnapshot
import org.astravia.android.domain.remote.GoalStatus
import org.astravia.android.domain.remote.SessionGoal
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.common_done
import org.astravia.android.resources.files_refresh
import org.astravia.android.resources.goal_mode_active
import org.astravia.android.resources.goal_mode_blocked
import org.astravia.android.resources.goal_mode_busy
import org.astravia.android.resources.goal_mode_clear
import org.astravia.android.resources.goal_mode_complete
import org.astravia.android.resources.goal_mode_confirm_clear
import org.astravia.android.resources.goal_mode_conflict
import org.astravia.android.resources.goal_mode_continuations
import org.astravia.android.resources.goal_mode_cost
import org.astravia.android.resources.goal_mode_execution_failed
import org.astravia.android.resources.goal_mode_failed
import org.astravia.android.resources.goal_mode_limit
import org.astravia.android.resources.goal_mode_no_progress
import org.astravia.android.resources.goal_mode_objective
import org.astravia.android.resources.goal_mode_pause
import org.astravia.android.resources.goal_mode_paused
import org.astravia.android.resources.goal_mode_restored
import org.astravia.android.resources.goal_mode_resume
import org.astravia.android.resources.goal_mode_seconds
import org.astravia.android.resources.goal_mode_session_resume_failed
import org.astravia.android.resources.goal_mode_session_start_failed
import org.astravia.android.resources.goal_mode_start
import org.astravia.android.resources.goal_mode_text_only
import org.astravia.android.resources.goal_mode_title
import org.astravia.android.resources.goal_mode_tokens
import org.astravia.android.resources.goal_mode_truncated
import org.astravia.android.resources.goal_mode_usage_limited
import org.jetbrains.compose.resources.stringResource

@Composable
private fun GoalStatus.label() = stringResource(
    when (this) {
        GoalStatus.Active -> Res.string.goal_mode_active
        GoalStatus.Paused -> Res.string.goal_mode_paused
        GoalStatus.Blocked -> Res.string.goal_mode_blocked
        GoalStatus.UsageLimited -> Res.string.goal_mode_usage_limited
        GoalStatus.Complete -> Res.string.goal_mode_complete
    },
)

@Composable
internal fun GoalModeButton(goal: SessionGoal?, onOpen: () -> Unit) {
    val title = stringResource(Res.string.goal_mode_title)
    val label = goal?.status?.label() ?: title
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        onClick = onOpen,
        modifier = Modifier.testTag("chat.goal").semantics { contentDescription = if (goal == null) title else "$title · $label" },
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Flag, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun GoalSummary(goal: SessionGoal) {
    Text(goal.status.label(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Text(goal.objective, style = MaterialTheme.typography.bodyLarge)
    val detail = when (goal.reason) {
        GoalReason.Restored -> stringResource(Res.string.goal_mode_restored)
        GoalReason.ExecutionFailed -> stringResource(Res.string.goal_mode_execution_failed)
        GoalReason.NoProgress -> stringResource(Res.string.goal_mode_no_progress)
        GoalReason.SessionStartFailed -> stringResource(Res.string.goal_mode_session_start_failed)
        GoalReason.SessionResumeFailed -> stringResource(Res.string.goal_mode_session_resume_failed)
        null -> goal.detail
    }
    if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium)
    if (goal.truncated) Text(stringResource(Res.string.goal_mode_truncated), style = MaterialTheme.typography.bodySmall)
    listOf(
        stringResource(Res.string.goal_mode_tokens) to goal.tokensUsed.toString(),
        stringResource(Res.string.goal_mode_seconds) to goal.timeUsedSeconds.toString(),
        stringResource(Res.string.goal_mode_continuations) to goal.continuationCount.toString(),
    ).forEach { (name, value) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun GoalModeDialog(
    snapshot: GoalSnapshot?,
    draft: PromptDraft,
    onDraftChange: (PromptDraft) -> Unit,
    onDismiss: () -> Unit,
    onAction: suspend (GoalAction) -> GoalResult,
    newSession: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val currentDraft by rememberUpdatedState(draft)
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<GoalResult?>(null) }
    var clearing by remember { mutableStateOf<SessionGoal?>(null) }
    val goal = snapshot?.goal
    fun run(action: GoalAction) {
        if (busy) return
        busy = true
        result = null
        val sent = draft
        scope.launch {
            val outcome = onAction(action)
            result = outcome
            busy = false
            if (!newSession && action is GoalAction.Start && outcome == GoalResult.Ok && currentDraft == sent) {
                onDraftChange(PromptDraft())
            }
        }
    }
    LaunchedEffect(Unit) {
        if (!newSession && snapshot == null) run(GoalAction.Read)
    }
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 680.dp), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.goal_mode_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onDismiss, enabled = !busy, modifier = Modifier.testTag("goal.done")) {
                        Text(stringResource(Res.string.common_done))
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val problem = when (result) {
                    GoalResult.Busy -> Res.string.goal_mode_busy
                    GoalResult.Conflict -> Res.string.goal_mode_conflict
                    GoalResult.Failed -> Res.string.goal_mode_failed
                    else -> null
                }
                if (problem != null) Text(stringResource(problem), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("goal.error"))
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (goal != null) {
                        GoalSummary(goal)
                        if (goal.status == GoalStatus.Active) {
                            Button({ run(GoalAction.Pause(goal)) }, Modifier.fillMaxWidth().testTag("goal.pause"), enabled = !busy) {
                                Text(stringResource(Res.string.goal_mode_pause))
                            }
                        } else if (goal.status != GoalStatus.Complete) {
                            Text(stringResource(Res.string.goal_mode_cost), style = MaterialTheme.typography.bodySmall)
                            Button({ run(GoalAction.Resume(goal)) }, Modifier.fillMaxWidth().testTag("goal.resume"), enabled = !busy) {
                                Text(stringResource(Res.string.goal_mode_resume))
                            }
                        }
                        TextButton({ clearing = goal }, Modifier.testTag("goal.clear"), enabled = !busy) {
                            Text(stringResource(Res.string.goal_mode_clear), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (newSession || (snapshot != null && (goal == null || goal.status == GoalStatus.Complete))) {
                        if (draft.isPlainText) {
                            val tooLong = draft.trimmedText.length > GoalAction.MAX_LENGTH
                            OutlinedTextField(
                                value = draft.text,
                                onValueChange = { onDraftChange(draft.copy(text = it)) },
                                modifier = Modifier.fillMaxWidth().testTag("goal.objective"),
                                label = { Text(stringResource(Res.string.goal_mode_objective)) },
                                minLines = 3,
                                maxLines = 8,
                                isError = tooLong,
                                enabled = !busy,
                            )
                            Text(stringResource(if (tooLong) Res.string.goal_mode_limit else Res.string.goal_mode_cost), style = MaterialTheme.typography.bodySmall)
                            Button(
                                { run(GoalAction.Start(draft.trimmedText, goal)) },
                                Modifier.fillMaxWidth().testTag("goal.start"),
                                enabled = !busy && draft.canStartGoal,
                            ) { Text(stringResource(Res.string.goal_mode_start)) }
                        } else {
                            Text(stringResource(Res.string.goal_mode_text_only))
                        }
                    }
                }
                if (!newSession) {
                    TextButton({ run(GoalAction.Read) }, Modifier.testTag("goal.refresh"), enabled = !busy) {
                        Text(stringResource(Res.string.files_refresh))
                    }
                }
            }
        }
    }
    clearing?.let { selected ->
        AlertDialog(
            onDismissRequest = { clearing = null },
            title = { Text(stringResource(Res.string.goal_mode_clear)) },
            text = { Text(stringResource(Res.string.goal_mode_confirm_clear)) },
            confirmButton = {
                TextButton({ clearing = null; run(GoalAction.Clear(selected)) }, Modifier.testTag("goal.confirm")) {
                    Text(stringResource(Res.string.goal_mode_clear), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton({ clearing = null }, Modifier.testTag("goal.cancel")) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}
