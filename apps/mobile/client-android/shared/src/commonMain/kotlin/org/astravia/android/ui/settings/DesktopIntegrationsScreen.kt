package org.astravia.android.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.DesktopSettingsClient
import org.astravia.android.domain.remote.IntegrationAction
import org.astravia.android.domain.remote.IntegrationCatalog
import org.astravia.android.domain.remote.IntegrationDraft
import org.astravia.android.domain.remote.IntegrationItem
import org.astravia.android.domain.remote.IntegrationKind
import org.astravia.android.domain.remote.SettingsReply
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.desktop_change_reload
import org.astravia.android.resources.desktop_change_wait
import org.astravia.android.resources.desktop_install_plugin
import org.astravia.android.resources.desktop_integration_add
import org.astravia.android.resources.desktop_integration_api
import org.astravia.android.resources.desktop_integration_configure
import org.astravia.android.resources.desktop_integration_default
import org.astravia.android.resources.desktop_integration_choose
import org.astravia.android.resources.desktop_integration_disable
import org.astravia.android.resources.desktop_integration_disabled
import org.astravia.android.resources.desktop_integration_discover
import org.astravia.android.resources.desktop_integration_edit
import org.astravia.android.resources.desktop_integration_empty
import org.astravia.android.resources.desktop_integration_enable
import org.astravia.android.resources.desktop_integration_enabled
import org.astravia.android.resources.desktop_integration_exists
import org.astravia.android.resources.desktop_integration_help
import org.astravia.android.resources.desktop_integration_id
import org.astravia.android.resources.desktop_integration_make_default
import org.astravia.android.resources.desktop_integration_mcp_id
import org.astravia.android.resources.desktop_integration_model_rules
import org.astravia.android.resources.desktop_integration_models
import org.astravia.android.resources.desktop_integration_name
import org.astravia.android.resources.desktop_integration_probe
import org.astravia.android.resources.desktop_integration_provider_id
import org.astravia.android.resources.desktop_integration_reachable
import org.astravia.android.resources.desktop_integration_reload
import org.astravia.android.resources.desktop_integration_remove
import org.astravia.android.resources.desktop_integration_remove_message
import org.astravia.android.resources.desktop_integration_timeout
import org.astravia.android.resources.desktop_integration_tool_count
import org.astravia.android.resources.desktop_integration_transport
import org.astravia.android.resources.desktop_integration_url
import org.astravia.android.resources.desktop_integration_url_hint
import org.astravia.android.resources.desktop_integration_url_rule
import org.astravia.android.resources.desktop_integrations_offline
import org.astravia.android.resources.desktop_integrations_title
import org.astravia.android.resources.desktop_mcp
import org.astravia.android.resources.desktop_model_probe
import org.astravia.android.resources.desktop_plugins
import org.astravia.android.resources.desktop_providers
import org.astravia.android.resources.save
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.jetbrains.compose.resources.stringResource

private val IntegrationKind.label get() = when (this) {
    IntegrationKind.Plugin -> Res.string.desktop_plugins
    IntegrationKind.Mcp -> Res.string.desktop_mcp
    IntegrationKind.Provider -> Res.string.desktop_providers
}

@Composable
internal fun DesktopIntegrationsScreen(state: MirrorState, client: DesktopSettingsClient, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(Res.string.back)) }
            Text(stringResource(Res.string.desktop_integrations_title), style = MaterialTheme.typography.titleMedium)
        }
        if (!state.paired || !state.online || state.link.desktop?.desktopIntegrations != true) {
            Text(stringResource(Res.string.desktop_integrations_offline))
        } else key(state.desktop?.desktopIdentityKey, state.desktop?.pairingId) {
            IntegrationList(client)
        }
    }
}

@Composable
private fun IntegrationList(client: DesktopSettingsClient) {
    var kind by remember { mutableStateOf(IntegrationKind.Plugin) }
    var refresh by remember { mutableIntStateOf(0) }
    var catalog by remember(refresh) { mutableStateOf<IntegrationCatalog?>(null) }
    var busy by remember(refresh) { mutableStateOf(true) }
    var reply by remember(refresh) { mutableStateOf<SettingsReply<*>?>(null) }
    var editing by remember(refresh) { mutableStateOf<IntegrationDraft?>(null) }
    var removing by remember { mutableStateOf<IntegrationItem?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh) {
        when (val result = client.integrations()) {
            is SettingsReply.Loaded -> catalog = result.value
            else -> reply = result
        }
        busy = false
    }
    val current = catalog
    val enabled = !busy && reply != SettingsReply.Conflict
    fun perform(action: IntegrationAction) {
        if (!enabled || current == null) return
        busy = true
        reply = null
        scope.launch {
            val result = client.changeIntegration(current, action)
            busy = false
            if (result == SettingsReply.Changed) refresh++ else reply = result
        }
    }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        IntegrationKind.entries.forEach { category ->
            FilterChip(
                selected = kind == category, enabled = enabled,
                onClick = { kind = category; if (current != null) reply = null },
                label = { Text(stringResource(category.label)) }, modifier = Modifier.testTag("integrations." + category.wire),
            )
        }
    }
    Text(stringResource(Res.string.desktop_integration_help), style = MaterialTheme.typography.bodySmall)
    if (kind == IntegrationKind.Provider) {
        Text(stringResource(Res.string.desktop_model_probe), style = MaterialTheme.typography.bodySmall)
    }
    if (busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        if (current != null) Text(stringResource(Res.string.desktop_change_wait))
    }
    val result = reply
    when {
        result is SettingsReply.Tested && result.ok && kind == IntegrationKind.Provider ->
            Text(stringResource(Res.string.desktop_integration_reachable), Modifier.testTag("options.result"))
        result is SettingsReply.Tested && result.ok && result.tools != null ->
            Text(stringResource(Res.string.desktop_integration_tool_count, result.tools), Modifier.testTag("options.result"))
        editing == null -> DesktopFeedback(result)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        TextButton(onClick = { refresh++ }, enabled = !busy, modifier = Modifier.testTag("integrations.refresh")) {
            Text(stringResource(Res.string.desktop_change_reload))
        }
        if (current != null) {
            TextButton(
                enabled = enabled, modifier = Modifier.testTag("integrations.add"),
                onClick = {
                    if (kind == IntegrationKind.Plugin) perform(IntegrationAction.InstallPlugin)
                    else { reply = null; editing = IntegrationDraft(kind) }
                },
            ) { Text(stringResource(if (kind == IntegrationKind.Plugin) Res.string.desktop_install_plugin else Res.string.desktop_integration_add)) }
            TextButton(onClick = { perform(IntegrationAction.Configure(kind)) }, enabled = enabled,
                modifier = Modifier.testTag("integrations.configure")) { Text(stringResource(Res.string.desktop_integration_configure)) }
        }
    }
    if (current == null) return
    val rows = current.items.filter { it.kind == kind }
    LazyColumn(Modifier.fillMaxSize().testTag("integrations.list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (rows.isEmpty()) item { Text(stringResource(Res.string.desktop_integration_empty)) }
        items(rows, key = { it.kind.wire + ":" + it.id }) { item ->
            IntegrationRow(item, enabled, ::perform, edit = { reply = null; editing = IntegrationDraft(kind, item) }, remove = { removing = item })
        }
    }

    removing?.let { item ->
        AstraviaConfirmDialog(
            title = stringResource(Res.string.desktop_integration_remove),
            message = stringResource(Res.string.desktop_integration_remove_message, item.name),
            confirmLabel = stringResource(Res.string.desktop_integration_remove),
            onConfirm = { removing = null; perform(IntegrationAction.Remove(item)) },
            onDismiss = { removing = null },
        )
    }
    editing?.let { initial ->
        IntegrationEditor(initial, current, busy, result, save = { perform(IntegrationAction.Save(it)) },
            dismiss = { editing = null }, reload = { refresh++ })
    }
}

@Composable
private fun IntegrationRow(
    item: IntegrationItem, enabled: Boolean, perform: (IntegrationAction) -> Unit, edit: () -> Unit, remove: () -> Unit,
) {
    val tag = "integration." + item.id
    Card(Modifier.fillMaxWidth().testTag(tag)) {
        Column(Modifier.padding(12.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(item.id, item.type, item.version,
                stringResource(if (item.enabled) Res.string.desktop_integration_enabled else Res.string.desktop_integration_disabled)
            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            if (item.kind == IntegrationKind.Provider && item.models.isNotEmpty()) {
                var selected by remember(item) { mutableStateOf(item.defaultModel ?: item.models.first()) }
                item.defaultModel?.let { Text(stringResource(Res.string.desktop_integration_default) + " · " + it) }
                DesktopChoice(stringResource(Res.string.desktop_integration_choose), selected, item.models, "$tag.model", enabled) {
                    selected = it
                }
                TextButton(onClick = { perform(IntegrationAction.Default(item, selected)) },
                    enabled = enabled && item.enabled && selected != item.defaultModel && selected in item.models,
                    modifier = Modifier.testTag("$tag.default")) { Text(stringResource(Res.string.desktop_integration_make_default)) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                if (item.toggleable) TextButton(onClick = { perform(IntegrationAction.Toggle(item)) },
                    enabled = enabled, modifier = Modifier.testTag("$tag.toggle")) {
                    Text(stringResource(if (item.enabled) Res.string.desktop_integration_disable else Res.string.desktop_integration_enable))
                }
                if (item.canEdit) TextButton(onClick = edit, enabled = enabled, modifier = Modifier.testTag("$tag.edit")) {
                    Text(stringResource(Res.string.desktop_integration_edit))
                }
                if (item.canTest) TextButton(onClick = { perform(IntegrationAction.Test(item)) },
                    enabled = enabled, modifier = Modifier.testTag("$tag.test")) {
                    Text(stringResource(when (item.kind) {
                        IntegrationKind.Plugin -> Res.string.desktop_integration_reload
                        IntegrationKind.Mcp -> Res.string.desktop_integration_discover
                        IntegrationKind.Provider -> Res.string.desktop_integration_probe
                    }))
                }
            }
            Row {
                TextButton(onClick = { perform(IntegrationAction.Configure(item.kind, item)) },
                    enabled = enabled, modifier = Modifier.testTag("$tag.configure")) {
                    Text(stringResource(Res.string.desktop_integration_configure))
                }
                if (item.removable) TextButton(onClick = remove, enabled = enabled, modifier = Modifier.testTag("$tag.remove")) {
                    Text(stringResource(Res.string.desktop_integration_remove), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun IntegrationEditor(
    initial: IntegrationDraft, catalog: IntegrationCatalog, busy: Boolean, reply: SettingsReply<*>?,
    save: (IntegrationDraft) -> Unit, dismiss: () -> Unit, reload: () -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val creating = draft.original == null
    val mcp = draft.kind == IntegrationKind.Mcp
    val conflict = reply == SettingsReply.Conflict
    val enabled = !busy && !conflict
    val exists = creating && catalog.items.any { it.kind == draft.kind && it.id == draft.id }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(draft.kind.label)) },
        text = {
            Column {
                if (busy) Text(stringResource(Res.string.desktop_change_wait))
                DesktopFeedback(reply)
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (creating) {
                        OutlinedTextField(draft.id, { draft = draft.copy(id = it) }, enabled = enabled,
                            label = { Text(stringResource(Res.string.desktop_integration_id)) }, isError = exists,
                            singleLine = true, modifier = Modifier.testTag("integration.id"))
                        Text(stringResource(when {
                            exists -> Res.string.desktop_integration_exists
                            mcp -> Res.string.desktop_integration_mcp_id
                            else -> Res.string.desktop_integration_provider_id
                        }), style = MaterialTheme.typography.bodySmall)
                    } else Text(draft.id)
                    if (!mcp) OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, enabled = enabled,
                        label = { Text(stringResource(Res.string.desktop_integration_name)) }, singleLine = true,
                        isError = draft.name.trim().length > 128, modifier = Modifier.testTag("integration.name"))
                    DesktopChoice(
                        stringResource(if (mcp) Res.string.desktop_integration_transport else Res.string.desktop_integration_api),
                        draft.type, IntegrationDraft.options(draft.kind), "integration.type", enabled && (creating || !mcp),
                    ) { draft = draft.copy(type = it) }
                    if (draft.urlEditable) {
                        OutlinedTextField(draft.url, { draft = draft.copy(url = it) }, enabled = enabled, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            label = { Text(stringResource(Res.string.desktop_integration_url)) }, modifier = Modifier.testTag("integration.url"))
                        Text(stringResource(if (creating) Res.string.desktop_integration_url_rule else Res.string.desktop_integration_url_hint),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (mcp) {
                        OutlinedTextField(draft.timeout, { draft = draft.copy(timeout = it) }, enabled = enabled,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                            label = { Text(stringResource(Res.string.desktop_integration_timeout)) }, modifier = Modifier.testTag("integration.timeout"))
                    } else {
                        OutlinedTextField(draft.models, { draft = draft.copy(models = it) }, enabled = enabled, maxLines = 6,
                            label = { Text(stringResource(Res.string.desktop_integration_models)) }, modifier = Modifier.testTag("integration.models"))
                        Text(stringResource(Res.string.desktop_integration_model_rules), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            if (conflict) {
                TextButton(onClick = reload) { Text(stringResource(Res.string.desktop_change_reload)) }
            } else TextButton(onClick = { save(draft) }, enabled = enabled && draft != initial && draft.valid(catalog),
                modifier = Modifier.testTag("integration.save")) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
