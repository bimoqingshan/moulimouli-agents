package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.TimeZone
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.domain.remote.SearchFilters
import org.astravia.android.domain.remote.SessionTag
import org.astravia.android.domain.remote.TagCatalog
import org.astravia.android.domain.remote.TagChange
import org.astravia.android.domain.work.AutomationDate
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.confirm
import org.astravia.android.resources.delete
import org.astravia.android.resources.save
import org.astravia.android.resources.session_tags_all
import org.astravia.android.resources.session_tags_apply
import org.astravia.android.resources.session_tags_batch
import org.astravia.android.resources.session_tags_claw
import org.astravia.android.resources.session_tags_clear
import org.astravia.android.resources.session_tags_color
import org.astravia.android.resources.session_tags_conversation
import org.astravia.android.resources.session_tags_edit
import org.astravia.android.resources.session_tags_failed
import org.astravia.android.resources.session_tags_filter
import org.astravia.android.resources.session_tags_from_date
import org.astravia.android.resources.session_tags_invalid_date
import org.astravia.android.resources.session_tags_name
import org.astravia.android.resources.session_tags_new_tag
import org.astravia.android.resources.session_tags_project
import org.astravia.android.resources.session_tags_reload
import org.astravia.android.resources.session_tags_remove
import org.astravia.android.resources.session_tags_source
import org.astravia.android.resources.session_tags_title
import org.astravia.android.resources.session_tags_to_date
import org.jetbrains.compose.resources.stringResource

typealias TagRequest = suspend (String, String?, TagChange) -> TagCatalog?

private val colors = listOf("#ff5f57", "#ff9f0a", "#ffd60a", "#32d74b", "#0a84ff", "#bf5af0", "#98989d", "#ff375f")

private fun tagColor(hex: String) = Color(hex.drop(1).toInt(16) or 0xff000000.toInt())

@Composable
fun SessionTagsDialog(
    desktopId: String,
    sessionId: String? = null,
    onTags: TagRequest?,
    projects: List<RemoteProjectSummary> = emptyList(),
    initial: SearchFilters = SearchFilters(),
    onApply: ((SearchFilters) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var filters by remember { mutableStateOf(initial) }
    var catalog by remember { mutableStateOf<TagCatalog?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SessionTag?>(null) }
    var deleting by remember { mutableStateOf<SessionTag?>(null) }
    val scope = rememberCoroutineScope()

    fun submit(change: TagChange) {
        if (busy || onTags == null) return
        busy = true
        failed = false
        scope.launch {
            val next = onTags(desktopId, sessionId, change)
            catalog = next
            failed = next == null
            if (next != null && next.tags.none { it.id == filters.tagId }) filters = filters.copy(tagId = null)
            busy = false
        }
    }
    LaunchedEffect(desktopId, sessionId) { submit(TagChange.List) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (onApply == null) Res.string.session_tags_title else Res.string.session_tags_filter)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("tags.body")) {
                if (onApply != null) {
                    FilterChoice(
                        stringResource(Res.string.session_tags_source), filters.sourceKind,
                        listOf(
                            "conversation" to stringResource(Res.string.session_tags_conversation),
                            "project" to stringResource(Res.string.session_tags_project),
                            "batch" to stringResource(Res.string.session_tags_batch),
                            "claw" to stringResource(Res.string.session_tags_claw),
                        ),
                    ) { filters = filters.copy(sourceKind = it) }
                    FilterChoice(
                        stringResource(Res.string.session_tags_project), filters.projectCwd,
                        projects.filterNot { it.isConversation }.map { it.cwd to it.name },
                    ) { filters = filters.copy(projectCwd = it) }
                    DayFilter(stringResource(Res.string.session_tags_from_date), filters.modifiedFrom, false) { filters = filters.copy(modifiedFrom = it) }
                    DayFilter(stringResource(Res.string.session_tags_to_date), filters.modifiedBefore, true) { filters = filters.copy(modifiedBefore = it) }
                    if (!filters.valid) Text(stringResource(Res.string.session_tags_invalid_date), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { filters = SearchFilters() }) { Text(stringResource(Res.string.session_tags_clear)) }
                    if (onTags != null) Text(stringResource(Res.string.session_tags_title), style = MaterialTheme.typography.titleSmall)
                }
                if (busy) LinearProgressIndicator()
                if (failed) {
                    Text(stringResource(Res.string.session_tags_failed), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { submit(TagChange.List) }) { Text(stringResource(Res.string.session_tags_reload)) }
                }
                catalog?.let { snapshot ->
                    snapshot.tags.forEach { tag ->
                        val selected = if (sessionId == null) filters.tagId == tag.id else tag.assigned
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = !busy,
                                modifier = Modifier.weight(1f).testTag("tags.choose." + tag.id).semantics { this.selected = selected },
                                onClick = {
                                    if (sessionId == null) filters = filters.copy(tagId = if (selected) null else tag.id)
                                    else submit(TagChange.Assign(snapshot.version, tag.id, !selected))
                                },
                            ) {
                                Checkbox(selected, onCheckedChange = null)
                                Box(Modifier.size(12.dp).background(tagColor(tag.color), CircleShape))
                                Text(tag.name, Modifier.weight(1f))
                            }
                            IconButton(enabled = !busy, onClick = { editing = tag }, modifier = Modifier.testTag("tags.edit." + tag.id)) {
                                Icon(Icons.Default.Edit, stringResource(Res.string.session_tags_edit))
                            }
                            IconButton(enabled = !busy, onClick = { deleting = tag }, modifier = Modifier.testTag("tags.delete." + tag.id)) {
                                Icon(Icons.Default.Delete, stringResource(Res.string.delete))
                            }
                        }
                    }
                    TextButton(enabled = !busy, onClick = { editing = SessionTag("", "", colors.first(), false) }, modifier = Modifier.testTag("tags.new")) {
                        Text(stringResource(Res.string.session_tags_new_tag))
                    }
                }
            }
        },
        confirmButton = {
            if (onApply != null) TextButton(
                enabled = filters.valid && !busy,
                modifier = Modifier.testTag("search.apply"),
                onClick = { onApply(filters); onDismiss() },
            ) { Text(stringResource(Res.string.session_tags_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(if (onApply == null) Res.string.close else Res.string.cancel)) } },
    )
    catalog?.let { snapshot ->
        editing?.let { draft ->
            TagEditor(draft, { editing = null }) {
                editing = null
                submit(TagChange.Save(snapshot.version, it.id.ifEmpty { null }, it.name, it.color))
            }
        }
        deleting?.let { target ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text(target.name) },
                text = { Text(stringResource(Res.string.session_tags_remove)) },
                confirmButton = {
                    TextButton(onClick = { deleting = null; submit(TagChange.Delete(snapshot.version, target.id)) }, modifier = Modifier.testTag("tags.confirmDelete")) { Text(stringResource(Res.string.delete)) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.cancel)) } },
            )
        }
    }
}

@Composable
private fun FilterChoice(label: String, value: String?, choices: List<Pair<String, String>>, onChange: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(label + " · " + (choices.firstOrNull { it.first == value }?.second ?: value ?: stringResource(Res.string.session_tags_all)))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(Res.string.session_tags_all)) }, onClick = { open = false; onChange(null) })
            choices.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onChange(id) }, modifier = Modifier.testTag("search.choice." + id))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayFilter(label: String, boundary: Long?, end: Boolean, onChange: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val day = boundary?.let { if (end) it - 1 else it }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { open = true }) {
            Text(label + (day?.let { " · " + DateFormat.getDateInstance().format(Date(it)) } ?: ""))
        }
        if (day != null) TextButton(onClick = { onChange(null) }) { Text(stringResource(Res.string.session_tags_all)) }
    }
    if (open) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = day?.let { AutomationDate.from(it).dayUtc }, yearRange = 1971..2100)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    picker.selectedDateMillis?.let { millis ->
                        val utc = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
                        val local = GregorianCalendar().apply {
                            clear()
                            set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH) + if (end) 1 else 0)
                        }
                        onChange(local.timeInMillis)
                    }
                    open = false
                }) { Text(stringResource(Res.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(Res.string.cancel)) } },
        ) { DatePicker(state = picker) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TagEditor(initial: SessionTag, onDismiss: () -> Unit, onSave: (SessionTag) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial.id.isEmpty()) Res.string.session_tags_new_tag else Res.string.session_tags_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.name, onValueChange = { draft = draft.copy(name = it) },
                    label = { Text(stringResource(Res.string.session_tags_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("tags.name"),
                )
                Text(stringResource(Res.string.session_tags_color))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { color ->
                        FilterChip(
                            selected = draft.color == color,
                            onClick = { draft = draft.copy(color = color) },
                            label = { Box(Modifier.size(20.dp).background(tagColor(color), CircleShape)) },
                            modifier = Modifier.testTag("tags.color." + color).semantics { contentDescription = color },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(draft) }, enabled = draft.name.trim().length in 1..64,
                modifier = Modifier.testTag("tags.save"),
            ) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
