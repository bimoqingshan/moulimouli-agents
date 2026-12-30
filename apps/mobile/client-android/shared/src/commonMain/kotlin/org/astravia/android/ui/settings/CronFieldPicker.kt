package org.astravia.android.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import org.astravia.android.domain.remote.AutomationCron
import org.astravia.android.domain.remote.AutomationCron.Field
import org.astravia.android.resources.Res
import org.astravia.android.resources.cron_picker_any
import org.astravia.android.resources.cron_picker_day
import org.astravia.android.resources.cron_picker_either
import org.astravia.android.resources.cron_picker_every_minute
import org.astravia.android.resources.cron_picker_hint
import org.astravia.android.resources.cron_picker_hour
import org.astravia.android.resources.cron_picker_minute
import org.astravia.android.resources.cron_picker_month
import org.astravia.android.resources.cron_picker_start
import org.astravia.android.resources.cron_picker_text_only
import org.astravia.android.resources.cron_picker_weekday
import org.astravia.android.resources.cancel
import org.astravia.android.resources.confirm
import org.jetbrains.compose.resources.stringResource

private val Field.title
    get() = when (this) {
        Field.Minute -> Res.string.cron_picker_minute
        Field.Hour -> Res.string.cron_picker_hour
        Field.Day -> Res.string.cron_picker_day
        Field.Month -> Res.string.cron_picker_month
        Field.Weekday -> Res.string.cron_picker_weekday
    }

@Composable
internal fun CronFieldPicker(text: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val plan = remember(text) { AutomationCron.parse(text) }
    var editing by remember(text) { mutableStateOf<Field?>(null) }
    if (plan == null) {
        if (text.isBlank()) {
            TextButton(onClick = { onChange("0 9 * * *") }, modifier = modifier.testTag("auto.cron.start")) {
                Text(stringResource(Res.string.cron_picker_start))
            }
        }
        return
    }
    Column(modifier) {
        for (field in Field.entries) {
            val selection = remember(plan, field) { plan.selection(field) }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .testTag("auto.cron.${field.name.lowercase()}")
                    .clickable(enabled = selection != null, role = Role.Button) { editing = field },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(field.title), style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (selection?.isEmpty() == true) stringResource(Res.string.cron_picker_any) else plan[field],
                    modifier = Modifier.weight(1f),
                    fontFamily = FontFamily.Monospace,
                    color = if (selection == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (selection == null) {
                    Text(stringResource(Res.string.cron_picker_text_only), style = MaterialTheme.typography.labelSmall)
                } else {
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val hint = when {
            plan.matchesEitherDay -> Res.string.cron_picker_either
            plan.normalized == "* * * * *" -> Res.string.cron_picker_every_minute
            else -> null
        }
        if (hint != null) Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
    }
    val field = editing ?: return
    var selected by remember(plan, field) { mutableStateOf(checkNotNull(plan.selection(field))) }
    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        onDismissRequest = { editing = null },
        title = { Text(stringResource(field.title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selected.isEmpty(),
                    onClick = { selected = emptySet() },
                    label = { Text(stringResource(Res.string.cron_picker_any)) },
                    modifier = Modifier.testTag("auto.cron.any"),
                )
                Text(stringResource(Res.string.cron_picker_hint), style = MaterialTheme.typography.bodySmall)
                AutomationNumberGrid(
                    field.values, selected, { selected = it }, "auto.cron.value", Modifier.fillMaxWidth(),
                ) { value ->
                    if (field == Field.Weekday) stringResource(automationWeekdays[value]) else value.toString()
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val result = checkNotNull(plan.replacing(field, selected))
                    editing = null
                    if (result != text) onChange(result)
                },
                modifier = Modifier.testTag("auto.cron.apply"),
            ) { Text(stringResource(Res.string.confirm)) }
        },
        dismissButton = {
            TextButton(onClick = { editing = null }, modifier = Modifier.testTag("auto.cron.cancel")) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}
