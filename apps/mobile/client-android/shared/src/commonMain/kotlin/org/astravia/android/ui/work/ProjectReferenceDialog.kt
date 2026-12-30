package org.astravia.android.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import org.astravia.android.domain.work.ProjectReference
import org.astravia.android.domain.work.ProjectReferencePage
import org.astravia.android.domain.work.ProjectReferenceScope
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.resources.Res
import org.astravia.android.resources.common_done
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.project_refs_empty
import org.astravia.android.resources.project_refs_failed
import org.astravia.android.resources.project_refs_file
import org.astravia.android.resources.project_refs_folder
import org.astravia.android.resources.project_refs_limit
import org.astravia.android.resources.project_refs_more
import org.astravia.android.resources.project_refs_remove
import org.astravia.android.resources.project_refs_search
import org.astravia.android.resources.project_refs_title
import org.jetbrains.compose.resources.stringResource

class ComposerReferences(
    val scope: ProjectReferenceScope,
    val search: suspend (ProjectReferenceScope, String) -> ProjectReferencePage?,
)

@Composable
internal fun ProjectReferenceChips(items: List<ProjectReference>, onRemove: (ProjectReference) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items, key = { it.id }) { item ->
            InputChip(
                selected = true,
                onClick = { onRemove(item) },
                label = { Text(item.path, Modifier.widthIn(max = 185.dp), maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                leadingIcon = { ReferenceIcon(item) },
                trailingIcon = { Icon(Icons.Filled.Close, stringResource(Res.string.project_refs_remove)) },
                modifier = Modifier.testTag("references.remove.${item.id}"),
            )
        }
    }
}

@Composable
private fun ReferenceIcon(item: ProjectReference) {
    if (item.isDirectory) Icon(Icons.Filled.Folder, stringResource(Res.string.project_refs_folder))
    else Icon(Icons.Filled.Description, stringResource(Res.string.project_refs_file))
}

@Composable
internal fun ProjectReferenceDialog(
    source: ComposerReferences,
    selected: List<ProjectReference>,
    onToggle: (ProjectReference) -> Unit,
    onDone: () -> Unit,
) {
    var query by remember(source.scope) { mutableStateOf("") }
    var retry by remember { mutableStateOf(0) }
    var page by remember(source.scope, query, retry) { mutableStateOf<ProjectReferencePage?>(null) }
    var loading by remember(source.scope, query, retry) { mutableStateOf(true) }
    LaunchedEffect(source.scope, query, retry) {
        if (query.isNotEmpty()) delay(300)
        page = source.search(source.scope, query)
        loading = false
    }
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 680.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.project_refs_title), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = query,
                    onValueChange = { if (it.length <= 200) query = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.project_refs_search)) },
                    modifier = Modifier.fillMaxWidth().testTag("references.search"),
                )
                Text(stringResource(Res.string.project_refs_limit), style = MaterialTheme.typography.bodySmall)
                val result = page
                when {
                    loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    result == null -> {
                        Text(stringResource(Res.string.project_refs_failed), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { retry++ }) { Text(stringResource(Res.string.files_retry)) }
                    }
                    else -> {
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            if (result.entries.isEmpty()) item { Text(stringResource(Res.string.project_refs_empty)) }
                            items(result.entries, key = { it.id }) { entry ->
                                val checked = entry in selected
                                val enabled = selected.size < PromptDraft.MAX_ATTACHMENTS || selected.any { it.path == entry.path }
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .toggleable(checked, enabled = enabled, role = Role.Checkbox) { onToggle(entry) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ReferenceIcon(entry)
                                    Text(entry.path, Modifier.weight(1f))
                                    Checkbox(checked, onCheckedChange = null, enabled = enabled)
                                }
                            }
                            if (result.hasMore) item { Text(stringResource(Res.string.project_refs_more)) }
                        }
                    }
                }
                TextButton(onClick = onDone, modifier = Modifier.align(Alignment.End).testTag("references.done")) {
                    Text(stringResource(Res.string.common_done))
                }
            }
        }
    }
}
