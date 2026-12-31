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
import androidx.compose.material3.HorizontalDivider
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
import org.astravia.android.domain.remote.SettingsReply
import org.astravia.android.domain.remote.SshAction
import org.astravia.android.domain.remote.SshCatalog
import org.astravia.android.domain.remote.SshHost
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.desktop_change_reload
import org.astravia.android.resources.desktop_change_wait
import org.astravia.android.resources.ssh_active
import org.astravia.android.resources.ssh_add
import org.astravia.android.resources.ssh_binding
import org.astravia.android.resources.ssh_close
import org.astravia.android.resources.ssh_connected
import org.astravia.android.resources.ssh_connecting
import org.astravia.android.resources.ssh_detected
import org.astravia.android.resources.ssh_disconnected
import org.astravia.android.resources.ssh_edit
import org.astravia.android.resources.ssh_empty
import org.astravia.android.resources.ssh_failed
import org.astravia.android.resources.ssh_forward
import org.astravia.android.resources.ssh_forward_label
import org.astravia.android.resources.ssh_intro
import org.astravia.android.resources.ssh_label
import org.astravia.android.resources.ssh_local
import org.astravia.android.resources.ssh_manual
import org.astravia.android.resources.ssh_offline
import org.astravia.android.resources.ssh_path
import org.astravia.android.resources.ssh_path_hint
import org.astravia.android.resources.ssh_plugin
import org.astravia.android.resources.ssh_port
import org.astravia.android.resources.ssh_port_hint
import org.astravia.android.resources.ssh_project
import org.astravia.android.resources.ssh_project_count
import org.astravia.android.resources.ssh_project_name
import org.astravia.android.resources.ssh_reconnecting
import org.astravia.android.resources.ssh_remote
import org.astravia.android.resources.ssh_remove
import org.astravia.android.resources.ssh_remove_warning
import org.astravia.android.resources.ssh_retry
import org.astravia.android.resources.ssh_save
import org.astravia.android.resources.ssh_target
import org.astravia.android.resources.ssh_target_hint
import org.astravia.android.resources.ssh_target_locked
import org.astravia.android.resources.ssh_test
import org.astravia.android.resources.ssh_title
import org.astravia.android.resources.ssh_unverifiable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopSshScreen(
    state: MirrorState, client: DesktopSettingsClient, refreshProjects: suspend () -> Unit, onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(Res.string.back)) }
            Text(stringResource(Res.string.ssh_title), style = MaterialTheme.typography.titleMedium)
        }
        if (!state.paired || !state.online || state.link.desktop?.canManageSsh != true) {
            Text(stringResource(Res.string.ssh_offline))
        } else key(state.desktop?.desktopIdentityKey, state.desktop?.pairingId) {
            SshHosts(client, refreshProjects)
        }
    }
}

@Composable
private fun SshHosts(client: DesktopSettingsClient, refreshProjects: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var data by remember(refresh) { mutableStateOf<SshCatalog?>(null) }
    var busy by remember(refresh) { mutableStateOf(true) }
    var feedback by remember(refresh) { mutableStateOf<SettingsReply<*>?>(null) }
    var editing by remember(refresh) { mutableStateOf<SshAction.Edit?>(null) }
    var removing by remember(refresh) { mutableStateOf<SshHost?>(null) }

    LaunchedEffect(refresh) {
        when (val result = client.ssh()) {
            is SettingsReply.Loaded -> data = result.value
            else -> feedback = result
        }
        busy = false
    }

    val catalog = data
    val enabled = !busy && feedback != SettingsReply.Conflict
    fun perform(change: SshAction) {
        if (catalog == null || !enabled) return
        busy = true
        feedback = null
        scope.launch {
            val reply = client.changeSsh(catalog, change)
            if (reply == SettingsReply.Changed) {
                refresh++
                if (change is SshAction.Project) refreshProjects()
            } else {
                feedback = reply
                busy = false
            }
        }
    }

    Text(stringResource(Res.string.ssh_intro), style = MaterialTheme.typography.bodySmall)
    if (busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        if (catalog != null) Text(stringResource(Res.string.desktop_change_wait))
    }
    if (editing == null) DesktopFeedback(feedback)
    Row(Modifier.fillMaxWidth()) {
        TextButton(enabled = !busy, onClick = { refresh++ }, modifier = Modifier.testTag("ssh.reload")) {
            Text(stringResource(Res.string.desktop_change_reload))
        }
        if (catalog != null) {
            TextButton(enabled = enabled, onClick = { feedback = null; editing = SshAction.SaveHost() },
                modifier = Modifier.testTag("ssh.add")) { Text(stringResource(Res.string.ssh_add)) }
        }
    }
    if (catalog == null) return
    LazyColumn(Modifier.fillMaxSize().testTag("ssh.list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (catalog.hosts.isEmpty()) item { Text(stringResource(Res.string.ssh_empty)) }
        items(catalog.hosts, key = { it.id }) { host ->
            HostCard(catalog, host, enabled) { change ->
                when (change) {
                    is SshAction.Edit -> { feedback = null; editing = change }
                    is SshAction.Remove -> removing = change.host
                    else -> perform(change)
                }
            }
        }
    }
    removing?.let { host ->
        AstraviaConfirmDialog(
            title = stringResource(Res.string.ssh_remove),
            message = stringResource(Res.string.ssh_remove_warning, host.label),
            confirmLabel = stringResource(Res.string.ssh_remove),
            onConfirm = { removing = null; perform(SshAction.Remove(host)) },
            onDismiss = { removing = null },
        )
    }
    editing?.let { initial ->
        SshEditor(initial, catalog, busy, feedback, ::perform, reload = { refresh++ }, dismiss = { editing = null })
    }
}

@Composable
private fun HostCard(catalog: SshCatalog, host: SshHost, enabled: Boolean, change: (SshAction) -> Unit) {
    val tag = "ssh." + host.id
    val status = when (host.status) {
        "connected" -> Res.string.ssh_connected
        "connecting" -> Res.string.ssh_connecting
        "disconnected" -> Res.string.ssh_disconnected
        else -> Res.string.ssh_unverifiable
    }
    Card(Modifier.fillMaxWidth().testTag(tag)) {
        Column(Modifier.padding(12.dp)) {
            Text(host.label, style = MaterialTheme.typography.titleMedium)
            Text(host.target + (host.port?.let { ":$it" } ?: "") + " · " + stringResource(status))
            Text(stringResource(Res.string.ssh_project_count, host.projectCount), style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { change(SshAction.Test(host)) }, enabled = enabled, modifier = Modifier.testTag("$tag.test")) {
                    Text(stringResource(Res.string.ssh_test))
                }
                TextButton(onClick = { change(SshAction.SaveHost(host)) }, enabled = enabled, modifier = Modifier.testTag("$tag.edit")) {
                    Text(stringResource(Res.string.ssh_edit))
                }
                TextButton(onClick = { change(SshAction.Remove(host)) }, enabled = enabled && !catalog.inUse(host),
                    modifier = Modifier.testTag("$tag.remove")) { Text(stringResource(Res.string.ssh_remove), color = MaterialTheme.colorScheme.error) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { change(SshAction.Project(host)) }, enabled = enabled, modifier = Modifier.testTag("$tag.project")) {
                    Text(stringResource(Res.string.ssh_project))
                }
                TextButton(onClick = { change(SshAction.Forward(host)) }, enabled = enabled, modifier = Modifier.testTag("$tag.forward")) {
                    Text(stringResource(Res.string.ssh_forward))
                }
            }
            catalog.forwards.filter { it.hostId == host.id }.forEach { forward ->
                HorizontalDivider()
                val sourceLabel = when (forward.source) {
                    "manual" -> Res.string.ssh_manual
                    "detected" -> Res.string.ssh_detected
                    else -> Res.string.ssh_plugin
                }
                val statusLabel = when (forward.status) {
                    "active" -> Res.string.ssh_active
                    "reconnecting" -> Res.string.ssh_reconnecting
                    else -> Res.string.ssh_failed
                }
                val binding = "$tag." + forward.remotePort
                Text(stringResource(Res.string.ssh_binding, forward.remotePort, forward.localPort), Modifier.testTag(binding))
                Text(listOfNotNull(forward.label, stringResource(sourceLabel), stringResource(statusLabel)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
                if (forward.editable) Row(Modifier.horizontalScroll(rememberScrollState())) {
                    if (forward.status == "failed") {
                        TextButton(enabled = enabled, onClick = { change(SshAction.ChangeForward(host, forward, true)) },
                            modifier = Modifier.testTag("$binding.retry")) { Text(stringResource(Res.string.ssh_retry)) }
                    }
                    TextButton(enabled = enabled, onClick = { change(SshAction.ChangeForward(host, forward, false)) },
                        modifier = Modifier.testTag("$binding.close")) { Text(stringResource(Res.string.ssh_close)) }
                }
            }
        }
    }
}

@Composable
private fun SshEditor(
    initial: SshAction.Edit, catalog: SshCatalog, busy: Boolean, feedback: SettingsReply<*>?,
    save: (SshAction) -> Unit, reload: () -> Unit, dismiss: () -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val conflict = feedback == SettingsReply.Conflict
    val enabled = !busy && !conflict
    val title = when (initial) {
        is SshAction.SaveHost -> if (initial.host == null) Res.string.ssh_add else Res.string.ssh_edit
        is SshAction.Project -> Res.string.ssh_project
        is SshAction.Forward -> Res.string.ssh_forward
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                if (busy) Text(stringResource(Res.string.desktop_change_wait))
                DesktopFeedback(feedback)
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (val value = draft) {
                        is SshAction.SaveHost -> {
                            val editTarget = value.host?.let { it.targetEditable && !catalog.inUse(it) } ?: true
                            SshField("label", Res.string.ssh_label, value.label, enabled) { draft = value.copy(label = it) }
                            SshField("target", Res.string.ssh_target, value.target, enabled && editTarget) { draft = value.copy(target = it) }
                            SshField("port", Res.string.ssh_port, value.port, enabled && editTarget, true) { draft = value.copy(port = it) }
                            Text(stringResource(if (editTarget) Res.string.ssh_target_hint else Res.string.ssh_target_locked))
                        }
                        is SshAction.Project -> {
                            Text(value.host.label)
                            SshField("path", Res.string.ssh_path, value.path, enabled) { draft = value.copy(path = it) }
                            SshField("name", Res.string.ssh_project_name, value.name, enabled) { draft = value.copy(name = it) }
                            Text(stringResource(Res.string.ssh_path_hint))
                        }
                        is SshAction.Forward -> {
                            Text(value.host.label)
                            SshField("remote", Res.string.ssh_remote, value.remote, enabled, true) { draft = value.copy(remote = it) }
                            SshField("local", Res.string.ssh_local, value.local, enabled, true) { draft = value.copy(local = it) }
                            SshField("label", Res.string.ssh_forward_label, value.label, enabled) { draft = value.copy(label = it) }
                            Text(stringResource(Res.string.ssh_port_hint))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (conflict) TextButton(onClick = reload) { Text(stringResource(Res.string.desktop_change_reload)) }
            else TextButton(enabled = enabled && draft != initial && draft.payload(catalog) != null,
                onClick = { save(draft) }, modifier = Modifier.testTag("ssh.save")) { Text(stringResource(Res.string.ssh_save)) }
        },
        dismissButton = { TextButton(onClick = dismiss, modifier = Modifier.testTag("ssh.cancel")) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun SshField(
    tag: String, label: StringResource, value: String, enabled: Boolean, number: Boolean = false, change: (String) -> Unit,
) {
    OutlinedTextField(
        value, change, enabled = enabled, label = { Text(stringResource(label)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
        modifier = Modifier.fillMaxWidth().testTag("ssh.$tag"),
    )
}
