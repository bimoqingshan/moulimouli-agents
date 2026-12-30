package org.astravia.android.ui.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.astravia.android.domain.remote.ApprovalField
import org.astravia.android.domain.remote.ApprovalFieldKind
import org.astravia.android.domain.remote.RemoteApproval
import org.astravia.android.domain.work.ApprovalInbox
import org.astravia.android.domain.work.ApprovalResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.approvals_action
import org.astravia.android.resources.approvals_approve
import org.astravia.android.resources.approvals_deny
import org.astravia.android.resources.approvals_desktop_only
import org.astravia.android.resources.approvals_empty
import org.astravia.android.resources.approvals_expires
import org.astravia.android.resources.approvals_invalid
import org.astravia.android.resources.approvals_load_error
import org.astravia.android.resources.approvals_mcp
import org.astravia.android.resources.approvals_no
import org.astravia.android.resources.approvals_range
import org.astravia.android.resources.approvals_required
import org.astravia.android.resources.approvals_safety
import org.astravia.android.resources.approvals_sandbox
import org.astravia.android.resources.approvals_scope
import org.astravia.android.resources.approvals_send_error
import org.astravia.android.resources.approvals_setup
import org.astravia.android.resources.approvals_submit
import org.astravia.android.resources.approvals_target
import org.astravia.android.resources.approvals_title
import org.astravia.android.resources.approvals_unset
import org.astravia.android.resources.approvals_yes
import org.astravia.android.resources.files_refresh
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.link_offline
import org.astravia.android.ui.design.AstraviaSheet
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ApprovalLauncher(inbox: ApprovalInbox, onOpen: () -> Unit) {
    val state by inbox.state.collectAsState()
    if (state.items.isEmpty() && !state.failed) return
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().statusBarsPadding().testTag("approval-inbox"),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.VerifiedUser, contentDescription = null)
            Text(stringResource(Res.string.approvals_title), Modifier.weight(1f))
            Text(if (state.failed) stringResource(Res.string.files_retry) else state.items.size.toString())
        }
    }
}

@Composable
internal fun ApprovalSheet(inbox: ApprovalInbox, online: Boolean, allowed: Boolean, onDismiss: () -> Unit) {
    val state by inbox.state.collectAsState()
    LaunchedEffect(inbox, allowed) { if (allowed) inbox.refresh() }
    AstraviaSheet(onDismiss = onDismiss, title = stringResource(Res.string.approvals_title), expanded = true) {
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    stringResource(
                        when {
                            !online -> Res.string.link_offline
                            !allowed -> Res.string.approvals_setup
                            state.failed -> Res.string.approvals_load_error
                            !state.loading && state.items.isEmpty() -> Res.string.approvals_empty
                            else -> Res.string.approvals_safety
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (allowed) TextButton(onClick = inbox::refresh, enabled = !state.loading) { Text(stringResource(Res.string.files_refresh)) }
            }
            items(state.items, key = { it.id }) { item ->
                ApprovalCard(item, enabled = state.sending == null && !state.loading) { allow, values ->
                    inbox.respond(item, allow, values)
                }
            }
        }
    }
}

@Composable
internal fun ApprovalCard(
    item: RemoteApproval,
    enabled: Boolean,
    submit: suspend (Boolean, Map<String, JsonElement>) -> ApprovalResult,
) {
    val answers = remember(item) { mutableStateMapOf<String, JsonElement>().apply { putAll(item.defaults()) } }
    val scope = rememberCoroutineScope()
    var result by remember(item) { mutableStateOf<ApprovalResult?>(null) }
    fun decide(allow: Boolean) {
        scope.launch { result = submit(allow, answers.toMap()) }
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(when (item.kind) {
                    "sandbox" -> Res.string.approvals_sandbox
                    "mcp" -> Res.string.approvals_mcp
                    else -> Res.string.approvals_action
                }),
                style = MaterialTheme.typography.labelLarge,
            )
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.title.isNotEmpty()) Text(item.title, style = MaterialTheme.typography.titleMedium)
                    item.sessionTitle?.let { Text(it) }
                    item.message?.let { Text(it) }
                    item.scope?.let { Text(stringResource(Res.string.approvals_scope) + " · " + it) }
                    item.target?.let { Text(stringResource(Res.string.approvals_target) + " · " + it) }
                    item.details?.let { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    item.expiresAt?.let { Text(stringResource(Res.string.approvals_expires) + " · " + DateFormat.getTimeInstance().format(Date(it))) }
                }
            }
            if (item.desktopOnly) {
                Text(stringResource(Res.string.approvals_desktop_only))
            } else {
                item.fields.forEach { field ->
                    ApprovalEditor(field, answers[field.key]) { value ->
                        if (value == null) answers.remove(field.key) else answers[field.key] = value
                        result = null
                    }
                }
                if (result == ApprovalResult.Failed || result == ApprovalResult.Invalid) {
                    Text(
                        stringResource(if (result == ApprovalResult.Invalid) Res.string.approvals_invalid else Res.string.approvals_send_error),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { decide(false) }, enabled = enabled) {
                        Text(stringResource(Res.string.approvals_deny), color = MaterialTheme.colorScheme.error)
                    }
                    Button(onClick = { decide(true) }, enabled = enabled) {
                        Text(stringResource(if (item.kind == "mcp") Res.string.approvals_submit else Res.string.approvals_approve))
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalEditor(field: ApprovalField, value: JsonElement?, onChange: (JsonElement?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val required = if (field.required) " · " + stringResource(Res.string.approvals_required) else ""
        Text(field.title + required, style = MaterialTheme.typography.titleSmall)
        field.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (field.min != null || field.max != null) {
            Text(stringResource(Res.string.approvals_range) + " · ${field.min ?: "…"} – ${field.max ?: "…"}")
        }
        when (field.kind) {
            ApprovalFieldKind.Boolean -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(null to Res.string.approvals_unset, true to Res.string.approvals_yes, false to Res.string.approvals_no).forEach { (choice, label) ->
                    val option = choice?.let { JsonPrimitive(it) }
                    FilterChip(selected = option == value, onClick = { onChange(option) }, label = { Text(stringResource(label)) })
                }
            }
            ApprovalFieldKind.Single -> {
                for ((key, label) in field.options) {
                    val option = JsonPrimitive(key)
                    FilterChip(selected = value == option, onClick = { onChange(if (value == option) null else option) }, label = { Text(label) })
                }
            }
            ApprovalFieldKind.Multi -> {
                val selected = (value as? JsonArray).orEmpty()
                for ((key, label) in field.options) {
                    val option = JsonPrimitive(key)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = option in selected, onCheckedChange = {
                            onChange(JsonArray(if (it) selected + option else selected - option))
                        })
                        Text(label)
                    }
                }
            }
            else -> OutlinedTextField(
                value = (value as? JsonPrimitive)?.content.orEmpty(),
                onValueChange = { onChange(JsonPrimitive(it)) },
                label = { Text(field.format ?: field.title) },
                modifier = Modifier.fillMaxWidth().testTag("approval.field.${field.key}"),
            )
        }
    }
}
