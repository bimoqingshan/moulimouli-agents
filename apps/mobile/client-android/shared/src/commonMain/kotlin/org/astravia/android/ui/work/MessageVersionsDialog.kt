package org.astravia.android.ui.work

import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.resources.chat_attach_files
import org.astravia.android.resources.chat_attach_photos
import org.astravia.android.resources.chat_media_image
import org.astravia.android.resources.chat_remove_attachment
import org.astravia.android.resources.versions_keep
import org.astravia.android.resources.versions_add_failed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.MessageVersion
import org.astravia.android.domain.remote.MessageVersions
import org.astravia.android.domain.remote.MessageVersionAction
import org.astravia.android.domain.remote.MessageVersionResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.message_delete_action
import org.astravia.android.resources.message_delete_title
import org.astravia.android.resources.message_delete_warning
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.versions_busy
import org.astravia.android.resources.versions_caption
import org.astravia.android.resources.versions_conflict
import org.astravia.android.resources.versions_edit
import org.astravia.android.resources.versions_editor
import org.astravia.android.resources.versions_empty
import org.astravia.android.resources.versions_failed
import org.astravia.android.resources.versions_fork
import org.astravia.android.resources.versions_limit
import org.astravia.android.resources.versions_next
import org.astravia.android.resources.versions_older
import org.astravia.android.resources.versions_previous
import org.astravia.android.resources.versions_protected
import org.astravia.android.resources.versions_refresh
import org.astravia.android.resources.versions_send
import org.astravia.android.resources.versions_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MessageVersionsDialog(
    sessionId: String,
    actions: WorkActions,
    deletionAvailable: Boolean,
    onDismiss: () -> Unit,
    onOpenSession: (String) -> Unit,
) {
    var page by remember(sessionId) { mutableStateOf<MessageVersions?>(null) }
    var editing by remember(sessionId) { mutableStateOf<MessageVersion?>(null) }
    var deleting by remember(sessionId, deletionAvailable) { mutableStateOf<MessageVersion?>(null) }
    var kept by remember(editing) { mutableStateOf(editing?.materials?.indices?.toSet().orEmpty()) }
    var additions by remember(editing) { mutableStateOf(PromptDraft()) }
    var draft by remember(sessionId) { mutableStateOf("") }
    var problem by remember(sessionId) { mutableStateOf<StringResource?>(null) }
    var busy by remember(sessionId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun run(request: suspend () -> MessageVersionResult) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                when (val result = request()) {
                    is MessageVersionResult.Ready -> page = result.page
                    is MessageVersionResult.Forked -> {
                        onDismiss()
                        onOpenSession(result.session.id)
                    }
                    MessageVersionResult.Changed -> onDismiss()
                    MessageVersionResult.Conflict -> problem = Res.string.versions_conflict
                    MessageVersionResult.Busy -> problem = Res.string.versions_busy
                    MessageVersionResult.Failed -> problem = Res.string.versions_failed
                }
            } finally {
                busy = false
            }
        }
    }

    fun change(item: MessageVersion, action: MessageVersionAction) {
        val current = page ?: return
        run {
            val result = actions.changeMessageVersion(sessionId, current, item, action)
            if (action == MessageVersionAction.Delete &&
                (result == MessageVersionResult.Conflict || result == MessageVersionResult.Failed)
            ) page = null
            result
        }
    }

    LaunchedEffect(sessionId) { run { actions.messageVersions(sessionId) } }
    val item = editing
    val target = deleting
    Dialog(
        onDismissRequest = {
            if (!busy && target != null) deleting = null
            else if (!busy && item == null) onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 680.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (target != null) {
                    DeleteMessageReview(
                        message = target,
                        cancel = { deleting = null },
                        confirm = {
                            deleting = null
                            change(target, MessageVersionAction.Delete)
                        },
                    )
                    return@Column
                }
                Text(stringResource(if (item == null) Res.string.versions_title else Res.string.versions_editor),
                    style = MaterialTheme.typography.titleLarge)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (item == null) {
                    val current = page
                    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                        item { Text(stringResource(Res.string.versions_caption), style = MaterialTheme.typography.bodySmall) }
                        if (current != null) {
                            if (current.messages.isEmpty()) item { Text(stringResource(Res.string.versions_empty)) }
                            items(current.messages, key = { it.id }) { message ->
                                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                MessageVersionRow(
                                    message,
                                    busy,
                                    deletionAvailable,
                                    onEdit = {
                                        draft = message.text
                                        editing = message
                                        problem = null
                                    },
                                    onDelete = {
                                        deleting = message
                                        problem = null
                                    },
                                    onAction = { change(message, it) },
                                )
                            }
                            if (current.hasMore) item {
                                TextButton(onClick = { run { actions.messageVersions(sessionId, current) } }, enabled = !busy) {
                                    Text(stringResource(Res.string.versions_older))
                                }
                            }
                        }
                    }
                } else {
                    Text(stringResource(Res.string.versions_caption), style = MaterialTheme.typography.bodySmall)
                    if (item.canEditMaterials) {
                        val picker = rememberAttachmentLaunchers { pick ->
                            val files = (pick as? AttachmentPick.Picked)?.attachments
                            if (files == null || additions.attachments.size + files.size > PromptDraft.MAX_ATTACHMENTS ||
                                files.any { it.data.size !in 1..PromptDraft.MAX_ATTACHMENT_BYTES }
                            ) problem = Res.string.versions_add_failed
                            else {
                                additions = additions.copy(attachments = additions.attachments + files)
                                problem = null
                            }
                        }
                        if (item.materials.isNotEmpty()) {
                            Text(stringResource(Res.string.versions_keep), style = MaterialTheme.typography.bodySmall)
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item.materials.forEachIndexed { index, part ->
                                FilterChip(
                                    selected = index in kept,
                                    onClick = { kept = if (index in kept) kept - index else kept + index },
                                    enabled = !busy,
                                    label = { Text(part.name ?: stringResource(Res.string.chat_media_image)) },
                                    modifier = Modifier.testTag("versions.material.$index"),
                                )
                            }
                            additions.attachments.forEach { file ->
                                TextButton(
                                    onClick = { additions = additions.copy(attachments = additions.attachments - file) },
                                    enabled = !busy,
                                ) { Text(stringResource(Res.string.chat_remove_attachment, file.name)) }
                            }
                        }
                        Row {
                            val room = !busy && additions.attachments.size < PromptDraft.MAX_ATTACHMENTS
                            TextButton(onClick = picker.files, enabled = room, modifier = Modifier.testTag("versions.attach")) {
                                Text(stringResource(Res.string.chat_attach_files))
                            }
                            TextButton(onClick = picker.photos, enabled = room) { Text(stringResource(Res.string.chat_attach_photos)) }
                        }
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        enabled = !busy,
                        minLines = 3,
                        maxLines = 10,
                        label = { Text(stringResource(Res.string.versions_editor)) },
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).testTag("versions.draft"),
                    )
                    if (draft.length > 100_000) Text(stringResource(Res.string.versions_limit), color = MaterialTheme.colorScheme.error)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (item == null) {
                        TextButton(
                            onClick = { run { actions.messageVersions(sessionId) } },
                            enabled = !busy,
                            modifier = Modifier.testTag("versions.refresh"),
                        ) {
                            Text(stringResource(Res.string.versions_refresh))
                        }
                        TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.close)) }
                    } else {
                        TextButton(onClick = { editing = null }, enabled = !busy) { Text(stringResource(Res.string.cancel)) }
                        TextButton(
                            onClick = {
                                val action = if (item.materials.isEmpty() && additions.attachments.isEmpty()) MessageVersionAction.Edit(draft)
                                else MessageVersionAction.Revise(draft, kept, additions.attachments)
                                change(item, action)
                            },
                            modifier = Modifier.testTag("versions.send"),
                            enabled = !busy && draft.length <= 100_000 &&
                                (draft.isNotBlank() || kept.isNotEmpty() || additions.attachments.isNotEmpty()) &&
                                (draft != item.text || kept.size != item.materials.size || additions.attachments.isNotEmpty()),
                        ) { Text(stringResource(Res.string.versions_send)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeleteMessageReview(message: MessageVersion, cancel: () -> Unit, confirm: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.message_delete_title), style = MaterialTheme.typography.titleLarge)
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(stringResource(Res.string.message_delete_warning), style = MaterialTheme.typography.bodyMedium)
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(message.text, modifier = Modifier.testTag("versions.delete.text"))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = cancel) { Text(stringResource(Res.string.cancel)) }
            TextButton(onClick = confirm, modifier = Modifier.testTag("versions.delete.confirm")) {
                Text(stringResource(Res.string.message_delete_action), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun MessageVersionRow(
    item: MessageVersion,
    busy: Boolean,
    deletionAvailable: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAction: (MessageVersionAction) -> Unit,
) {
    if (item.text.isNotBlank()) Text(item.text, maxLines = 6, overflow = TextOverflow.Ellipsis)
    if (item.materials.isNotEmpty()) {
        val image = stringResource(Res.string.chat_media_image)
        Text(
            item.materials.joinToString(" · ") { it.name ?: image },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (!item.canRevise) Text(stringResource(Res.string.versions_protected), style = MaterialTheme.typography.bodySmall)
    if (item.count > 1) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { onAction(MessageVersionAction.Previous) },
                enabled = !busy && item.index > 0,
                modifier = Modifier.weight(1f).testTag("versions.previous.${item.id}"),
            ) { Text(stringResource(Res.string.versions_previous)) }
            Text("${item.index + 1} / ${item.count}")
            TextButton(
                onClick = { onAction(MessageVersionAction.Next) },
                enabled = !busy && item.index + 1 < item.count,
                modifier = Modifier.weight(1f).testTag("versions.next.${item.id}"),
            ) { Text(stringResource(Res.string.versions_next)) }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (item.canRevise) {
            TextButton(onClick = onEdit, enabled = !busy, modifier = Modifier.testTag("versions.edit.${item.id}")) {
                Text(stringResource(Res.string.versions_edit))
            }
        }
        TextButton(
            onClick = { onAction(MessageVersionAction.Fork) },
            enabled = !busy,
            modifier = Modifier.testTag("versions.fork.${item.id}"),
        ) { Text(stringResource(Res.string.versions_fork)) }
        if (item.canEdit && deletionAvailable) {
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onDelete, enabled = !busy, modifier = Modifier.testTag("versions.delete.${item.id}")) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.message_delete_action))
            }
        }
    }
}
