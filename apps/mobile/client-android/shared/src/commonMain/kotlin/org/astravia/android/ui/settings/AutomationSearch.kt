package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.work.AutomationListFilter
import org.astravia.android.domain.work.AutomationProjectScope
import org.astravia.android.domain.work.listCategory
import org.astravia.android.resources.Res
import org.astravia.android.resources.task_scope_all
import org.astravia.android.resources.work_conversation
import org.astravia.android.resources.task_filter_status
import org.astravia.android.resources.task_filter_enabled
import org.astravia.android.resources.task_filter_paused
import org.astravia.android.resources.task_filter_done
import org.astravia.android.resources.task_filter_session_deleted
import org.astravia.android.resources.task_filter_project_removed
import org.astravia.android.resources.task_filter_search
import org.astravia.android.resources.task_filter_clear
import org.astravia.android.resources.search_tab_all
import org.jetbrains.compose.resources.stringResource

private fun AutomationListFilter.title() = when (this) {
    AutomationListFilter.All -> Res.string.search_tab_all
    AutomationListFilter.Enabled -> Res.string.task_filter_enabled
    AutomationListFilter.Paused -> Res.string.task_filter_paused
    AutomationListFilter.Done -> Res.string.task_filter_done
}

@Composable
internal fun RemoteAutomationTask.listStatus(): String? {
    if (running) return null
    return stringResource(
        when (suspendedReason) {
            "session-deleted" -> Res.string.task_filter_session_deleted
            "project-removed" -> Res.string.task_filter_project_removed
            else -> listCategory.title()
        },
    )
}

@Composable
internal fun AutomationProjectScope.label() = when {
    isConversation -> stringResource(Res.string.work_conversation)
    name.isEmpty() || name == cwd -> cwd
    else -> "$name · $cwd"
}

@Composable
internal fun AutomationScopeMenu(
    options: List<AutomationProjectScope>,
    selected: AutomationProjectScope?,
    modifier: Modifier,
    onSelect: (AutomationProjectScope?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val all = stringResource(Res.string.task_scope_all)
    Box(modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("auto.scope")) {
            Text(selected?.label() ?: all, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(all) }, onClick = { onSelect(null); open = false })
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option.label()) }, onClick = { onSelect(option); open = false })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutomationSearch(
    query: String,
    filter: AutomationListFilter,
    onQuery: (String) -> Unit,
    onFilter: (AutomationListFilter) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth().testTag("auto.search"),
            placeholder = { Text(stringResource(Res.string.task_filter_search)) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = if (query.isEmpty()) null else {
                {
                    IconButton(onClick = { onQuery("") }, modifier = Modifier.testTag("auto.clear")) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.task_filter_clear))
                    }
                }
            },
        )
        val status = stringResource(Res.string.task_filter_status)
        FlowRow(
            modifier = Modifier.semantics { contentDescription = status },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AutomationListFilter.entries.forEach { option ->
                FilterChip(
                    selected = option == filter,
                    onClick = { onFilter(option) },
                    label = { Text(stringResource(option.title())) },
                    modifier = Modifier.testTag("auto.filter.${option.name.lowercase()}"),
                )
            }
        }
    }
}
