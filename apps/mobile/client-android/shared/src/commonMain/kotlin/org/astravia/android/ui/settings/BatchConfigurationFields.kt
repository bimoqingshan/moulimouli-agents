package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.BatchOptions
import org.astravia.android.domain.remote.BatchRecovery
import org.astravia.android.domain.remote.RemoteBatchConfiguration
import org.astravia.android.domain.remote.RemoteBatchProjectSummary
import org.astravia.android.domain.remote.RemoteBatchTaskItem
import org.astravia.android.resources.Res
import org.astravia.android.resources.batch_editor_default_model
import org.astravia.android.resources.batch_editor_inherit
import org.astravia.android.resources.batch_editor_instructions
import org.astravia.android.resources.batch_editor_model
import org.astravia.android.resources.batch_editor_notify
import org.astravia.android.resources.batch_editor_pattern_hint
import org.astravia.android.resources.batch_editor_patterns
import org.astravia.android.resources.batch_editor_recover_failed
import org.astravia.android.resources.batch_editor_reset_failed
import org.astravia.android.resources.batch_editor_reset_warning
import org.astravia.android.resources.batch_editor_resume_text
import org.astravia.android.resources.batch_editor_retry_failed
import org.astravia.android.resources.batch_editor_retry_warning
import org.astravia.android.resources.batch_editor_skills
import org.astravia.android.resources.batch_editor_timeout
import org.astravia.android.resources.batch_editor_warning
import org.astravia.android.resources.cancel
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun BatchSwitch(label: String, value: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(value, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun BatchAdvancedFields(
    options: BatchOptions,
    config: RemoteBatchConfiguration,
    timeout: String,
    patterns: String,
    enabled: Boolean,
    onChange: (RemoteBatchConfiguration) -> Unit,
    onTimeout: (String) -> Unit,
    onPatterns: (String) -> Unit,
) {
    var modelsOpen by remember { mutableStateOf(false) }
    var skillsOpen by remember { mutableStateOf(false) }
    val defaultLabel = stringResource(Res.string.batch_editor_default_model)
    Text(stringResource(Res.string.batch_editor_model), style = MaterialTheme.typography.titleSmall)
    Box {
        TextButton({ modelsOpen = true }, enabled = enabled, modifier = Modifier.testTag("batch.model")) {
            Text(config.modelKey ?: defaultLabel)
        }
        DropdownMenu(expanded = modelsOpen, onDismissRequest = { modelsOpen = false }) {
            DropdownMenuItem(text = { Text(defaultLabel) }, onClick = {
                onChange(config.copy(modelKey = null))
                modelsOpen = false
            })
            options.models.forEach { (key, name) ->
                DropdownMenuItem(text = { Text("$name · $key") }, onClick = {
                    onChange(config.copy(modelKey = key))
                    modelsOpen = false
                })
            }
        }
    }
    OutlinedTextField(
        timeout, onTimeout, singleLine = true, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text(stringResource(Res.string.batch_editor_timeout)) },
        isError = (timeout.toIntOrNull() ?: 0) !in 1..10_080, modifier = Modifier.fillMaxWidth().testTag("batch.timeout"),
    )
    BatchSwitch(stringResource(Res.string.batch_editor_notify), config.notifyEnabled, enabled) {
        onChange(config.copy(notifyEnabled = it))
    }
    OutlinedTextField(
        patterns, onPatterns, minLines = 2, maxLines = 5, enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("batch.patterns"),
        label = { Text(stringResource(Res.string.batch_editor_patterns)) },
        supportingText = { Text(stringResource(Res.string.batch_editor_pattern_hint)) },
    )
    if (options.skills.isNotEmpty()) {
        TextButton({ skillsOpen = !skillsOpen }, enabled = enabled, modifier = Modifier.testTag("batch.skills")) {
            Text(stringResource(Res.string.batch_editor_skills) + " · " + config.skills.size)
        }
        if (skillsOpen) options.skills.forEach { (key, name) ->
            val selected = key in config.skills
            val available = enabled && (selected || config.skills.size < 8)
            Row(
                Modifier.fillMaxWidth().testTag("batch.skill.$key")
                    .toggleable(selected, enabled = available, role = Role.Checkbox) {
                        onChange(config.copy(skills = if (it) config.skills + key else config.skills - key))
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(selected, onCheckedChange = null, enabled = available)
                Text(name)
            }
        }
    }
}

internal data class BatchReview(
    val project: RemoteBatchProjectSummary,
    val task: RemoteBatchTaskItem? = null,
    val retry: Boolean = false,
)

@Composable
internal fun BatchRecoveryDialog(
    review: BatchReview,
    onRecover: suspend (RemoteBatchProjectSummary, BatchRecovery) -> Boolean,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val (project, task, retry) = review
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val label = stringResource(when {
        task != null -> Res.string.batch_editor_resume_text
        retry -> Res.string.batch_editor_retry_failed
        else -> Res.string.batch_editor_reset_failed
    })
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text(project.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failed) Text(stringResource(Res.string.batch_editor_recover_failed), color = MaterialTheme.colorScheme.error)
                if (project.executionMode == "full-access") Text(stringResource(Res.string.batch_editor_warning), color = MaterialTheme.colorScheme.error)
                if (project.executionMode == "inherit") Text(stringResource(Res.string.batch_editor_inherit), color = MaterialTheme.colorScheme.error)
                if (task == null) {
                    Text(stringResource(if (retry) Res.string.batch_editor_retry_warning else Res.string.batch_editor_reset_warning))
                    project.tasks.filter { it.status == "failed" }.forEach { Text(it.name) }
                } else {
                    Text(task.name)
                    OutlinedTextField(text, { text = it }, modifier = Modifier.testTag("batch.instructions"),
                        enabled = !sending, label = { Text(stringResource(Res.string.batch_editor_instructions)) })
                }
            }
        },
        dismissButton = { TextButton(onDismiss, enabled = !sending) { Text(stringResource(Res.string.cancel)) } },
        confirmButton = {
            TextButton(
                enabled = !sending && !failed && (task == null || text.isNotBlank()),
                modifier = Modifier.testTag("batch.confirmRecovery"),
                onClick = {
                    if (sending) return@TextButton
                    sending = true
                    val action = when {
                        task != null -> BatchRecovery.Resume(task, text)
                        retry -> BatchRecovery.Retry
                        else -> BatchRecovery.Reset
                    }
                    scope.launch {
                        failed = !onRecover(project, action)
                        sending = false
                        if (!failed) onDismiss()
                    }
                },
            ) { Text(label) }
        },
    )
}
