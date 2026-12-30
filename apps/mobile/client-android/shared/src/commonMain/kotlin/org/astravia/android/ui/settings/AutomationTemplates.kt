package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.resources.Res
import org.astravia.android.resources.task_template_apply
import org.astravia.android.resources.task_template_hint
import org.astravia.android.resources.task_template_menu
import org.astravia.android.resources.task_template_morning_brief_name
import org.astravia.android.resources.task_template_morning_brief_prompt
import org.astravia.android.resources.task_template_morning_brief_schedule
import org.astravia.android.resources.task_template_daily_summary_name
import org.astravia.android.resources.task_template_daily_summary_prompt
import org.astravia.android.resources.task_template_daily_summary_schedule
import org.astravia.android.resources.task_template_weekly_review_name
import org.astravia.android.resources.task_template_weekly_review_prompt
import org.astravia.android.resources.task_template_weekly_review_schedule
import org.astravia.android.resources.cancel
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class TaskTemplate(
    val nameKey: StringResource,
    val prompt: StringResource,
    val schedule: StringResource,
    val hour: Int,
    val weekdays: List<Int>,
) {
    MorningBrief(
        Res.string.task_template_morning_brief_name, Res.string.task_template_morning_brief_prompt,
        Res.string.task_template_morning_brief_schedule, 9, listOf(1, 2, 3, 4, 5),
    ),
    DailySummary(
        Res.string.task_template_daily_summary_name, Res.string.task_template_daily_summary_prompt,
        Res.string.task_template_daily_summary_schedule, 18, emptyList(),
    ),
    WeeklyReview(
        Res.string.task_template_weekly_review_name, Res.string.task_template_weekly_review_prompt,
        Res.string.task_template_weekly_review_schedule, 17, listOf(5),
    ),
}

@Composable
internal fun AutomationTemplates(
    enabled: Boolean,
    onApply: (RemoteAutomationCreateRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<TaskTemplate?>(null) }
    Box(modifier) {
        TextButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.testTag("auto.templates"),
        ) { Text(stringResource(Res.string.task_template_menu)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TaskTemplate.entries.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(item.nameKey))
                            Text(stringResource(item.schedule), style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    onClick = { open = false; selection = item },
                    modifier = Modifier.testTag("auto.template.${item.name}"),
                )
            }
        }
    }
    val item = selection ?: return
    val name = stringResource(item.nameKey)
    val prompt = stringResource(item.prompt)
    AlertDialog(
        onDismissRequest = { selection = null },
        title = { Text(name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(item.schedule), style = MaterialTheme.typography.titleSmall)
                Text(prompt)
                Text(stringResource(Res.string.task_template_hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                enabled = enabled,
                onClick = {
                    selection = null
                    onApply(RemoteAutomationCreateRequest(
                        name, prompt, scheduleKind = if (item.weekdays.isEmpty()) "daily" else "weekly",
                        hour = item.hour, weekdays = item.weekdays,
                    ))
                },
                modifier = Modifier.testTag("auto.template.apply"),
            ) { Text(stringResource(Res.string.task_template_apply)) }
        },
        dismissButton = {
            TextButton(onClick = { selection = null }, modifier = Modifier.testTag("auto.template.cancel")) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}
