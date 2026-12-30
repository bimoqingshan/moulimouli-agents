package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.astravia.android.domain.work.AutomationInstruction
import org.astravia.android.domain.work.TaskSkillShortcut
import org.astravia.android.domain.work.matching
import org.astravia.android.resources.Res
import org.astravia.android.resources.automations_prompt_label
import org.astravia.android.resources.cancel
import org.astravia.android.resources.common_done
import org.astravia.android.resources.skills_failed
import org.astravia.android.resources.skills_retry
import org.astravia.android.resources.task_prompt_edit
import org.astravia.android.resources.task_prompt_empty
import org.astravia.android.resources.task_prompt_preview
import org.astravia.android.resources.task_shortcut_dismiss
import org.astravia.android.resources.task_shortcut_hint
import org.astravia.android.resources.task_shortcut_no_match
import org.astravia.android.resources.task_skill_remove
import org.astravia.android.resources.task_skill_title
import org.astravia.android.ui.chat.MarkdownContent
import org.astravia.android.ui.work.ComposerSkills
import org.jetbrains.compose.resources.stringResource

internal enum class TaskPromptMode { Edit, Preview }

@Composable
internal fun TaskPromptDialog(
    instruction: AutomationInstruction,
    initialMode: TaskPromptMode,
    cwd: String?,
    skills: ComposerSkills?,
    onDismiss: () -> Unit,
    onDone: (AutomationInstruction) -> Unit,
) {
    var selected by remember { mutableStateOf(instruction) }
    var draft by remember { mutableStateOf(TextFieldValue(instruction.body)) }
    var mode by remember { mutableStateOf(initialMode) }
    val title = stringResource(Res.string.automations_prompt_label)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("auto.prompt.cancel")) {
                        Text(stringResource(Res.string.cancel))
                    }
                    Text(
                        title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    TextButton(onClick = { onDone(selected.copy(body = draft.text)) }, modifier = Modifier.testTag("auto.prompt.done")) {
                        Text(stringResource(Res.string.common_done))
                    }
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    TaskPromptMode.entries.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = mode == choice,
                            onClick = { mode = choice },
                            shape = SegmentedButtonDefaults.itemShape(index, TaskPromptMode.entries.size),
                            modifier = Modifier.testTag("auto.prompt.mode.${choice.name.lowercase()}"),
                        ) {
                            Text(stringResource(if (choice == TaskPromptMode.Edit) Res.string.task_prompt_edit else Res.string.task_prompt_preview))
                        }
                    }
                }
                selected.skill?.let { skill ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${stringResource(Res.string.task_skill_title)} · ${skill.name}",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).testTag("auto.prompt.skill"),
                        )
                        TextButton(
                            onClick = { selected = selected.withSkill(null, cwd) }, modifier = Modifier.testTag("auto.prompt.removeSkill"),
                        ) { Text(stringResource(Res.string.task_skill_remove)) }
                    }
                }
                when (mode) {
                    TaskPromptMode.Edit -> {
                        TaskSkillSuggestions(draft.text, cwd, skills) {
                            selected = it
                            draft = TextFieldValue(it.body)
                        }
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            label = { Text(title) },
                            placeholder = { if (skills != null) Text(stringResource(Res.string.task_shortcut_hint)) },
                            modifier = Modifier.fillMaxWidth().weight(1f).testTag("auto.prompt.draft"),
                        )
                    }
                    TaskPromptMode.Preview -> Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                        if (draft.text.isBlank()) {
                            Text(
                                stringResource(Res.string.task_prompt_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("auto.prompt.empty"),
                            )
                        } else {
                            MarkdownContent(draft.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TaskSkillSuggestions(
    text: String,
    cwd: String?,
    skills: ComposerSkills?,
    onPick: (AutomationInstruction) -> Unit,
) {
    if (skills == null) return
    val shortcut = remember(text) { TaskSkillShortcut.read(text) } ?: return
    var dismissed by remember(cwd, shortcut.query) { mutableStateOf(false) }
    if (dismissed) return
    LaunchedEffect(cwd) { skills.onLoad() }
    val catalog = skills.catalog
    val options = remember(catalog, shortcut.query) { catalog.options?.matching(shortcut.query) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        when {
            catalog.failed -> TextButton(onClick = skills.onLoad, modifier = Modifier.weight(1f).testTag("auto.suggest.retry")) {
                Text("${stringResource(Res.string.skills_failed)} · ${stringResource(Res.string.skills_retry)}")
            }
            options == null -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            options.isEmpty() -> Text(
                stringResource(Res.string.task_shortcut_no_match), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).testTag("auto.suggest.empty"),
            )
            else -> key(shortcut.query, cwd) {
                LazyRow(Modifier.weight(1f).testTag("auto.suggest.list"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(options, key = { it.id }) { option ->
                        OutlinedButton(
                            onClick = { onPick(shortcut.selecting(option, cwd)) },
                            modifier = Modifier.testTag("auto.suggest.${option.name}"),
                        ) {
                            Text(if (option.displayName == option.name) option.name else "${option.displayName} · ${option.name}")
                        }
                    }
                }
            }
        }
        IconButton(onClick = { dismissed = true }, modifier = Modifier.testTag("auto.suggest.dismiss")) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.task_shortcut_dismiss))
        }
    }
}
