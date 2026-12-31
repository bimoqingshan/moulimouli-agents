package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.DesktopSettingsClient
import org.astravia.android.domain.remote.KnowledgeSettings
import org.astravia.android.domain.remote.SettingsReply
import org.astravia.android.domain.remote.TaskNotifications
import org.astravia.android.domain.remote.WebhookNotification
import org.astravia.android.resources.Res
import org.astravia.android.resources.close
import org.astravia.android.resources.desktop_change_cancelled
import org.astravia.android.resources.desktop_change_conflict
import org.astravia.android.resources.desktop_change_default
import org.astravia.android.resources.desktop_change_failed
import org.astravia.android.resources.desktop_change_hint
import org.astravia.android.resources.desktop_change_ok
import org.astravia.android.resources.desktop_change_reload
import org.astravia.android.resources.desktop_change_test
import org.astravia.android.resources.desktop_change_unavailable
import org.astravia.android.resources.desktop_change_wait
import org.astravia.android.resources.ssh_duplicate
import org.astravia.android.resources.ssh_in_use
import org.astravia.android.resources.desktop_integration_reachable
import org.astravia.android.resources.desktop_model_probe
import org.astravia.android.resources.desktop_knowledge_enabled
import org.astravia.android.resources.desktop_knowledge_interval
import org.astravia.android.resources.desktop_knowledge_level
import org.astravia.android.resources.desktop_knowledge_manual
import org.astravia.android.resources.desktop_knowledge_minutes
import org.astravia.android.resources.desktop_knowledge_missing
import org.astravia.android.resources.desktop_knowledge_model
import org.astravia.android.resources.desktop_knowledge_title
import org.astravia.android.resources.desktop_knowledge_workers
import org.astravia.android.resources.desktop_notification_access
import org.astravia.android.resources.desktop_notification_always
import org.astravia.android.resources.desktop_notification_claw
import org.astravia.android.resources.desktop_notification_disabled
import org.astravia.android.resources.desktop_notification_event
import org.astravia.android.resources.desktop_notification_failure
import org.astravia.android.resources.desktop_notification_help
import org.astravia.android.resources.desktop_notification_missing
import org.astravia.android.resources.desktop_notification_none
import org.astravia.android.resources.desktop_notification_success
import org.astravia.android.resources.desktop_notification_template
import org.astravia.android.resources.desktop_notification_title
import org.astravia.android.resources.desktop_notification_webhooks
import org.astravia.android.resources.save
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopChoice(
    label: String, value: String, options: List<String>, tag: String, enabled: Boolean,
    display: @Composable (String) -> String = { it }, onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(
            onClick = { expanded = true }, enabled = enabled && (options.size > 1 || value !in options),
            modifier = Modifier.fillMaxWidth().testTag(tag),
        ) { Text(display(value)) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(display(option)) }, modifier = Modifier.testTag("$tag.$option"),
                    onClick = { expanded = false; onSelect(option) },
                )
            }
        }
    }
}

@Composable
internal fun DesktopFeedback(result: SettingsReply<*>?) {
    val message = when (result) {
        SettingsReply.Failed -> Res.string.desktop_change_failed
        SettingsReply.Cancelled -> Res.string.desktop_change_cancelled
        SettingsReply.Conflict -> Res.string.desktop_change_conflict
        SettingsReply.Duplicate -> Res.string.ssh_duplicate
        SettingsReply.InUse -> Res.string.ssh_in_use
        is SettingsReply.Tested -> if (result.ok) Res.string.desktop_change_ok else Res.string.desktop_change_unavailable
        else -> return
    }
    Text(stringResource(message), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("options.result"))
}

@Composable
private fun DesktopCheck(label: String, checked: Boolean, enabled: Boolean, tag: String, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Checkbox(checked, change, enabled = enabled, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun <T : Any> DesktopEditor(
    title: String,
    load: suspend () -> SettingsReply<T>,
    save: suspend (T, T) -> SettingsReply<T>,
    valid: (T, T) -> Boolean,
    dismiss: () -> Unit,
    onSaved: () -> Unit,
    loadingHint: String? = null,
    canTest: (T) -> Boolean = { false },
    test: (suspend (T) -> SettingsReply<Nothing>)? = null,
    fields: @Composable (T, T, Boolean, (T) -> Unit) -> Unit,
) {
    var refresh by remember { mutableIntStateOf(0) }
    var original by remember(refresh) { mutableStateOf<T?>(null) }
    var draft by remember(refresh) { mutableStateOf<T?>(null) }
    var busy by remember(refresh) { mutableStateOf(true) }
    var reply by remember(refresh) { mutableStateOf<SettingsReply<*>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh) {
        val result = load()
        if (result is SettingsReply.Loaded) {
            original = result.value
            draft = result.value
        } else reply = result
        busy = false
    }
    val base = original
    val current = draft
    val enabled = !busy && reply != SettingsReply.Conflict
    val canSubmit = enabled && base != null && current != null && valid(base, current)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            Column {
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (base != null) Text(stringResource(Res.string.desktop_change_wait))
                }
                if (base == null && loadingHint != null) Text(loadingHint)
                if ((reply as? SettingsReply.Tested)?.ok == true) {
                    Text(stringResource(Res.string.desktop_integration_reachable), Modifier.testTag("options.result"))
                } else DesktopFeedback(reply)
                if (base != null && current != null) {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        fields(base, current, enabled) { draft = it; reply = null }
                        if (test != null) {
                            Text(stringResource(Res.string.desktop_model_probe), style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                enabled = canSubmit && canTest(current), modifier = Modifier.testTag("options.test"),
                                onClick = {
                                    busy = true
                                    reply = null
                                    scope.launch { reply = test(current); busy = false }
                                },
                            ) { Text(stringResource(Res.string.desktop_change_test)) }
                        }
                        Text(stringResource(Res.string.desktop_change_hint), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            if (base == null || current == null || reply == SettingsReply.Conflict) {
                TextButton(enabled = !busy, onClick = { refresh++ }, modifier = Modifier.testTag("options.reload")) {
                    Text(stringResource(Res.string.desktop_change_reload))
                }
            } else {
                TextButton(
                    enabled = canSubmit && base != current, modifier = Modifier.testTag("options.save"),
                    onClick = {
                        busy = true
                        reply = null
                        scope.launch {
                            val result = save(base, current)
                            busy = false
                            if (result is SettingsReply.Loaded) {
                                onSaved()
                                dismiss()
                            } else reply = result
                        }
                    },
                ) { Text(stringResource(Res.string.save)) }
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss, modifier = Modifier.testTag("options.close")) { Text(stringResource(Res.string.close)) }
        },
    )
}

@Composable
internal fun KnowledgeSettingsDialog(client: DesktopSettingsClient, onSaved: () -> Unit, dismiss: () -> Unit) {
    DesktopEditor(
        title = stringResource(Res.string.desktop_knowledge_title),
        load = { client.knowledge() },
        save = { _, draft -> client.knowledge(draft) },
        valid = { _, draft -> draft.validSelection },
        canTest = { it.model != null },
        test = { client.testKnowledge(it.modelKey) },
        dismiss = dismiss, onSaved = onSaved,
    ) { _, draft, enabled, edit ->
        val default = stringResource(Res.string.desktop_change_default)
        DesktopCheck(stringResource(Res.string.desktop_knowledge_enabled), draft.enabled, enabled, "knowledge.enabled") {
            edit(draft.copy(enabled = it))
        }
        DesktopChoice(
            stringResource(Res.string.desktop_knowledge_interval), draft.intervalMinutes.toString(),
            KnowledgeSettings.intervals.map(Int::toString), "knowledge.interval", enabled,
            display = { if (it == "0") stringResource(Res.string.desktop_knowledge_manual) else stringResource(Res.string.desktop_knowledge_minutes, it.toInt()) },
        ) { edit(draft.copy(intervalMinutes = it.toInt())) }
        DesktopChoice(
            stringResource(Res.string.desktop_knowledge_workers), draft.concurrency.toString(),
            KnowledgeSettings.workers.map(Int::toString), "knowledge.workers", enabled,
        ) { edit(draft.copy(concurrency = it.toInt())) }
        DesktopChoice(
            stringResource(Res.string.desktop_knowledge_model), draft.modelKey, listOf("") + draft.models.map { it.key },
            "knowledge.model", enabled, display = { key ->
                if (key.isEmpty()) default else draft.models.find { it.key == key }?.let { it.name + " · " + it.provider } ?: key
            },
        ) { edit(draft.copy(modelKey = it, reasoningLevel = "")) }
        if (draft.model?.thinkingLevels?.isNotEmpty() == true || draft.reasoningLevel.isNotEmpty()) {
            DesktopChoice(
                stringResource(Res.string.desktop_knowledge_level), draft.reasoningLevel,
                listOf("") + draft.model?.thinkingLevels.orEmpty(), "knowledge.level", enabled, display = { it.ifEmpty { default } },
            ) { edit(draft.copy(reasoningLevel = it)) }
        }
        if (!draft.validSelection) Text(stringResource(Res.string.desktop_knowledge_missing), color = MaterialTheme.colorScheme.error)
    }
}

private val TaskNotifications.delivery get() = notification?.takeIf { it.webhookIds.isNotEmpty() }

@Composable
internal fun TaskNotificationDialog(
    id: String, title: String, client: DesktopSettingsClient, onSaved: () -> Unit, dismiss: () -> Unit,
) {
    DesktopEditor(
        title = stringResource(Res.string.desktop_notification_title) + " · " + title,
        load = { client.notifications(id) },
        loadingHint = stringResource(Res.string.desktop_notification_access),
        save = { original, draft -> client.saveNotifications(original, draft.notifyClaw, draft.delivery) },
        valid = { original, draft -> original.allows(draft.delivery) && (original.notification != draft.delivery || original.notifyClaw != draft.notifyClaw) },
        dismiss = dismiss, onSaved = onSaved,
    ) { original, draft, enabled, edit ->
        DesktopCheck(stringResource(Res.string.desktop_notification_claw), draft.notifyClaw, enabled, "notify.claw") {
            edit(draft.copy(notifyClaw = it))
        }
        Text(stringResource(Res.string.desktop_notification_webhooks), style = MaterialTheme.typography.titleSmall)
        val config = draft.notification ?: WebhookNotification(emptyList(), "always", "")
        val ids = config.webhookIds
        if (draft.webhooks.isEmpty()) Text(stringResource(Res.string.desktop_notification_none))
        draft.webhooks.forEach { hook ->
            DesktopCheck(
                if (hook.enabled) hook.name else stringResource(Res.string.desktop_notification_disabled, hook.name),
                hook.id in ids, enabled && (hook.enabled || hook.id in original.notification?.webhookIds.orEmpty()), "notify.hook.${hook.id}",
            ) { checked ->
                edit(draft.copy(notification = config.copy(webhookIds = if (checked) ids + hook.id else ids - hook.id)))
            }
        }
        ids.filter { id -> draft.webhooks.none { it.id == id } }.forEach { missing ->
            TextButton(onClick = { edit(draft.copy(notification = config.copy(webhookIds = ids - missing))) },
                enabled = enabled, modifier = Modifier.testTag("notify.remove.$missing")) {
                Text(stringResource(Res.string.desktop_notification_missing, missing))
            }
        }
        if (ids.isNotEmpty()) {
            val events = mapOf(
                "always" to Res.string.desktop_notification_always,
                "success" to Res.string.desktop_notification_success,
                "failure" to Res.string.desktop_notification_failure,
            )
            DesktopChoice(
                stringResource(Res.string.desktop_notification_event), config.`when`, events.keys.toList(), "notify.when", enabled,
                display = { stringResource(events.getValue(it)) },
            ) { edit(draft.copy(notification = config.copy(`when` = it))) }
            OutlinedTextField(
                value = config.template, onValueChange = { edit(draft.copy(notification = config.copy(template = it))) },
                label = { Text(stringResource(Res.string.desktop_notification_template)) }, enabled = enabled,
                isError = config.template.isBlank() || config.template.length > 8192, maxLines = 5, modifier = Modifier.fillMaxWidth().testTag("notify.template"),
            )
            Text(stringResource(Res.string.desktop_notification_help), style = MaterialTheme.typography.bodySmall)
        }
    }
}
