package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import org.astravia.android.domain.remote.BatchCreationResult
import org.astravia.android.domain.remote.RemoteBatchCreateRequest
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.domain.remote.canBeBatchSource
import org.astravia.android.resources.Res
import org.astravia.android.resources.automations_prompt_label
import org.astravia.android.resources.batch_editor_create
import org.astravia.android.resources.batch_editor_empty
import org.astravia.android.resources.batch_editor_failed
import org.astravia.android.resources.batch_editor_folders
import org.astravia.android.resources.batch_editor_full
import org.astravia.android.resources.batch_editor_intro
import org.astravia.android.resources.batch_editor_invalid_name
import org.astravia.android.resources.batch_editor_name
import org.astravia.android.resources.batch_editor_parallel
import org.astravia.android.resources.batch_editor_sandbox
import org.astravia.android.resources.batch_editor_taken
import org.astravia.android.resources.batch_editor_title
import org.astravia.android.resources.batch_editor_warning
import org.astravia.android.resources.cancel
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun BatchProjectEditor(
    projects: List<RemoteProjectSummary>,
    onCreate: (RemoteBatchCreateRequest, (BatchCreationResult) -> Unit) -> Unit,
    onClose: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var folders by remember { mutableStateOf(emptyList<String>()) }
    var parallel by remember { mutableStateOf("1") }
    var full by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<BatchCreationResult?>(null) }
    val draft = RemoteBatchCreateRequest(name, prompt, folders, parallel.toIntOrNull() ?: 0, full)
    val sources = projects.filter { it.canBeBatchSource }

    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        onDismissRequest = { if (!saving) onClose() },
        title = { Text(stringResource(Res.string.batch_editor_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                problem?.let {
                    Text(
                        stringResource(if (it == BatchCreationResult.NameTaken) Res.string.batch_editor_taken else Res.string.batch_editor_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.batch_editor_intro), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        name, { name = it; problem = null },
                        singleLine = true, enabled = !saving,
                        isError = name.isNotEmpty() && !draft.nameIsValid,
                        label = { Text(stringResource(Res.string.batch_editor_name)) },
                        modifier = Modifier.fillMaxWidth().testTag("batch.name"),
                    )
                    if (name.isNotEmpty() && !draft.nameIsValid) {
                        Text(stringResource(Res.string.batch_editor_invalid_name), color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(
                        prompt, { prompt = it }, enabled = !saving,
                        minLines = 2, maxLines = 5,
                        label = { Text(stringResource(Res.string.automations_prompt_label)) },
                        modifier = Modifier.fillMaxWidth().testTag("batch.prompt"),
                    )
                    Text(stringResource(Res.string.batch_editor_folders), style = MaterialTheme.typography.titleSmall)
                    if (sources.isEmpty()) Text(stringResource(Res.string.batch_editor_empty))
                    sources.forEach { project ->
                        val selected = project.cwd in folders
                        Row(
                            Modifier.fillMaxWidth().testTag("batch.folder.${project.cwd}")
                                .toggleable(selected, enabled = !saving, role = Role.Checkbox) {
                                    folders = if (it) folders + project.cwd else folders - project.cwd
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(selected, onCheckedChange = null, enabled = !saving)
                            Column {
                                Text(project.name)
                                Text(project.cwd, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    OutlinedTextField(
                        parallel, { parallel = it }, singleLine = true, enabled = !saving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(Res.string.batch_editor_parallel)) },
                        isError = draft.concurrency !in 1..64, modifier = Modifier.fillMaxWidth().testTag("batch.parallel"),
                    )
                    Row(
                        Modifier.fillMaxWidth().toggleable(full, enabled = !saving, role = Role.Switch) { full = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(Res.string.batch_editor_full), modifier = Modifier.weight(1f))
                        Switch(full, onCheckedChange = null, enabled = !saving)
                    }
                    if (full) Text(stringResource(Res.string.batch_editor_warning), color = MaterialTheme.colorScheme.error)
                    else Text(stringResource(Res.string.batch_editor_sandbox), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !saving) { Text(stringResource(Res.string.cancel)) } },
        confirmButton = {
            TextButton(
                modifier = Modifier.testTag("batch.create"),
                enabled = !saving && draft.isValid(projects),
                onClick = {
                    if (!saving) {
                        saving = true
                        problem = null
                        onCreate(draft) { result ->
                            saving = false
                            if (result == BatchCreationResult.Created) onClose() else problem = result
                        }
                    }
                },
            ) { Text(stringResource(Res.string.batch_editor_create)) }
        },
    )
}
