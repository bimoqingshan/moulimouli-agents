package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.remote.AutomationPreviewResult
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.resources.Res
import org.astravia.android.resources.automation_day_sun
import org.astravia.android.resources.automation_day_sat
import org.astravia.android.resources.automation_day_fri
import org.astravia.android.resources.automation_day_thu
import org.astravia.android.resources.automation_day_wed
import org.astravia.android.resources.automation_day_tue
import org.astravia.android.resources.automation_day_mon
import org.astravia.android.resources.task_cron_title
import org.astravia.android.resources.task_cron_expression
import org.astravia.android.resources.task_cron_example
import org.astravia.android.resources.task_cron_hint
import org.astravia.android.resources.task_cron_invalid
import org.astravia.android.resources.calendar_plan_days
import org.astravia.android.resources.calendar_plan_failed
import org.astravia.android.resources.calendar_plan_hint
import org.astravia.android.resources.calendar_plan_hourly
import org.astravia.android.resources.calendar_plan_last
import org.astravia.android.resources.calendar_plan_loading
import org.astravia.android.resources.calendar_plan_minute
import org.astravia.android.resources.calendar_plan_monthly
import org.astravia.android.resources.calendar_plan_next
import org.astravia.android.resources.session_retry
import org.jetbrains.compose.resources.stringResource
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

internal val automationWeekdays = listOf(
    Res.string.automation_day_sun, Res.string.automation_day_mon, Res.string.automation_day_tue,
    Res.string.automation_day_wed, Res.string.automation_day_thu, Res.string.automation_day_fri, Res.string.automation_day_sat,
)

@Composable
internal fun HourlyMinute(text: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text(stringResource(Res.string.calendar_plan_minute)) },
        modifier = Modifier.fillMaxWidth().testTag("auto.minute"),
    )
}

@Composable
internal fun MonthDays(
    days: Set<Int>,
    lastDay: Boolean,
    onDays: (Set<Int>) -> Unit,
    onLastDay: (Boolean) -> Unit,
) {
    Text(stringResource(Res.string.calendar_plan_days), style = MaterialTheme.typography.labelMedium)
    AutomationNumberGrid(1..31, days, onDays, "auto.monthday", Modifier.fillMaxWidth())
    FilterChip(
        selected = lastDay,
        onClick = { onLastDay(!lastDay) },
        label = { Text(stringResource(Res.string.calendar_plan_last)) },
        modifier = Modifier.testTag("auto.lastDay"),
    )
    Text(stringResource(Res.string.calendar_plan_hint), style = MaterialTheme.typography.bodySmall)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AutomationNumberGrid(
    values: IntRange,
    selected: Set<Int>,
    onChange: (Set<Int>) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    label: @Composable (Int) -> String = { it.toString() },
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        maxItemsInEachRow = 7,
    ) {
        for (value in values) {
            val chosen = value in selected
            Surface(
                selected = chosen,
                onClick = { onChange(if (chosen) selected - value else selected + value) },
                color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = CircleShape,
                modifier = Modifier.testTag("$tag.$value"),
            ) {
                Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
                    Text(label(value), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun CronField(text: String, invalid: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
        label = { Text(stringResource(Res.string.task_cron_expression)) },
        placeholder = { Text(stringResource(Res.string.task_cron_example)) },
        isError = invalid && text.isNotBlank(),
        modifier = Modifier.fillMaxWidth().testTag("auto.cron"),
    )
    Text(stringResource(Res.string.task_cron_hint), style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun CalendarPreview(result: AutomationPreviewResult?, custom: Boolean, onRetry: () -> Unit) {
    when {
        result == null -> Text(stringResource(Res.string.calendar_plan_loading), style = MaterialTheme.typography.bodySmall)
        result is AutomationPreviewResult.Ready -> {
            val next = result.preview
            val formatter = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).apply {
                timeZone = TimeZone.getTimeZone(next.timeZone)
            }
            Text(stringResource(Res.string.calendar_plan_next), style = MaterialTheme.typography.labelMedium)
            Text(
                "${formatter.format(Date(next.nextRunAt))} · ${next.timeZone}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("auto.preview"),
            )
        }
        custom && result == AutomationPreviewResult.Invalid -> Text(
            stringResource(Res.string.task_cron_invalid),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("auto.cron.invalid"),
        )
        else -> {
            Text(stringResource(Res.string.calendar_plan_failed), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onRetry, modifier = Modifier.testTag("auto.preview.retry")) {
                Text(stringResource(Res.string.session_retry))
            }
        }
    }
}

@Composable
internal fun RemoteAutomationTask.scheduleLabel(): String {
    val plan = timing ?: return scheduleSummary
    if (plan.cron != null) return "${stringResource(Res.string.task_cron_title)} · ${plan.cron}"
    if (plan.scheduleKind == "hourly") {
        return stringResource(Res.string.calendar_plan_hourly) + " :%02d".format(plan.minute)
    }
    if (plan.scheduleKind == "monthly") {
        val days = plan.monthDays.orEmpty().map(Int::toString).toMutableList()
        if (plan.lastDay == true) days.add(stringResource(Res.string.calendar_plan_last))
        return listOf(
            stringResource(Res.string.calendar_plan_monthly),
            days.joinToString(", "),
            "%02d:%02d".format(plan.hour, plan.minute),
        ).joinToString(" · ")
    }
    return scheduleSummary
}
