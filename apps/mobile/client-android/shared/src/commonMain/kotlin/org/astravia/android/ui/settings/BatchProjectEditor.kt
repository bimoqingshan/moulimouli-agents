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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.BatchOptions
import org.astravia.android.domain.remote.RemoteBatchProjectSummary
import org.astravia.android.domain.remote.RemoteBatchConfiguration
import org.astravia.android.resources.batch_editor_edit
import org.astravia.android.resources.batch_editor_edit_hint
import org.astravia.android.resources.batch_editor_inherit
import org.astravia.android.resources.batch_editor_append
import org.astravia.android.resources.batch_editor_options_failed
import org.astravia.android.resources.batch_editor_update_failed
import org.astravia.android.resources.save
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
    editing: RemoteBatchProjectSummary?,
    advanced: Boolean,
    onOptions: suspend (RemoteBatchProjectSummary?) -> BatchOptions?,
    onUpdate: suspend (RemoteBatchProjectSummary, RemoteBatchCreateRequest) -> Boolean,
    onCreate: (RemoteBatchCreateRequest, (BatchCreationResult) -> Unit) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf<BatchOptions?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf<RemoteBatchConfiguration?>(null) }
    var timeout by remember { mutableStateOf("") }
    var patterns by remember { mutableStateOf("") }
    var inherit by remember { mutableStateOf(editing?.executionMode == "inherit") }
    var name by remember { mutableStateOf(editing?.name.orEmpty()) }
    var prompt by remember { mutableStateOf(editing?.prompt.orEmpty()) }
    var folders by remember { mutableStateOf(emptyList<String>()) }
    var parallel by remember { mutableStateOf((editing?.concurrency ?: 1).toString()) }
    var full by remember { mutableStateOf(editing?.executionMode == "full-access") }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<BatchCreationResult?>(null) }
    LaunchedEffect(advanced, editing?.id) {
        if (advanced) {
            val loaded = onOptions(editing)
            loadFailed = loaded == null
            if (loaded != null) {
                options = loaded
                settings = loaded.configuration
                timeout = loaded.configuration.timeoutMinutes.toString()
                patterns = loaded.configuration.artifactPatterns.joinToString("\n")
            }
        }
    }
    val draft = RemoteBatchCreateRequest(
        name, prompt, folders, parallel.toIntOrNull() ?: 0, full,
        settings?.copy(
            timeoutMinutes = timeout.toIntOrNull() ?: 0,
            artifactPatterns = patterns.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        ), inherit,
    )
    val sources = projects.filter { it.canBeBatchSource && it.cwd != editing?.id && options?.sources?.contains(it.cwd) != true }

    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        onDismissRequest = { if (!saving) onClose() },
        title = { Text(stringResource(if (editing == null) Res.string.batch_editor_title else Res.string.batch_editor_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                problem?.let {
                    Text(
                        stringResource(if (editing != null) Res.string.batch_editor_update_failed else if (it == BatchCreationResult.NameTaken) Res.string.batch_editor_taken else Res.string.batch_editor_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) fields@{
                    if (loadFailed) Text(stringResource(Res.string.batch_editor_options_failed), color = MaterialTheme.colorScheme.error)
                    if (advanced && options == null) {
                        if (!loadFailed) androidx.compose.material3.CircularProgressIndicator()
                        return@fields
                    }
                    Text(stringResource(if (editing == null) Res.string.batch_editor_intro else Res.string.batch_editor_edit_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        name, { name = it; problem = null },
                        singleLine = true, enabled = !saving && editing == null,
                        isError = editing == null && name.isNotEmpty() && !draft.nameIsValid,
                        label = { Text(stringResource(Res.string.batch_editor_name)) },
                        modifier = Modifier.fillMaxWidth().testTag("batch.name"),
                    )
                    if (editing == null && name.isNotEmpty() && !draft.nameIsValid) {
                        Text(stringResource(Res.string.batch_editor_invalid_name), color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(
                        prompt, { prompt = it }, enabled = !saving,
                        minLines = 2, maxLines = 5,
                        label = { Text(stringResource(Res.string.automations_prompt_label)) },
                        modifier = Modifier.fillMaxWidth().testTag("batch.prompt"),
                    )
                    Text(stringResource(if (editing == null) Res.string.batch_editor_folders else Res.string.batch_editor_append), style = MaterialTheme.typography.titleSmall)
                    if (editing == null && sources.isEmpty()) Text(stringResource(Res.string.batch_editor_empty))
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
                    if (editing != null) {
                        BatchSwitch(stringResource(Res.string.batch_editor_inherit), inherit, !saving) { inherit = it }
                    }
                    if (!inherit) {
                        BatchSwitch(stringResource(Res.string.batch_editor_full), full, !saving) { full = it }
                        if (full) Text(stringResource(Res.string.batch_editor_warning), color = MaterialTheme.colorScheme.error)
                        else Text(stringResource(Res.string.batch_editor_sandbox), style = MaterialTheme.typography.bodySmall)
                    }
                    val catalog = options
                    val config = settings
                    if (catalog != null && config != null) {
                        BatchAdvancedFields(catalog, config, timeout, patterns, !saving,
                            onChange = { settings = it }, onTimeout = { timeout = it }, onPatterns = { patterns = it })
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !saving) { Text(stringResource(Res.string.cancel)) } },
        confirmButton = {
            TextButton(
                modifier = Modifier.testTag(if (editing == null) "batch.create" else "batch.save"),
                enabled = !saving && (!advanced || options != null) && draft.isValid(projects, editing = editing != null),
                onClick = {
                    if (!saving) {
                        saving = true
                        problem = null
                        if (editing != null) {
                            scope.launch {
                                val saved = onUpdate(editing, draft)
                                saving = false
                                if (saved) onClose() else problem = BatchCreationResult.Failed
                            }
                        } else onCreate(draft) { result ->
                            saving = false
                            if (result == BatchCreationResult.Created) onClose() else problem = result
                        }
                    }
                },
            ) { Text(stringResource(if (editing == null) Res.string.batch_editor_create else Res.string.save)) }
        },
    )
}
