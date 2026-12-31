package org.astravia.android.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.KnowledgeRecordResult
import org.astravia.android.domain.remote.RemoteKnowledgeBase
import org.astravia.android.domain.remote.RemoteKnowledgeEntry
import org.astravia.android.domain.remote.RemoteKnowledgeReadResponse
import org.astravia.android.domain.work.KnowledgeBatch
import org.astravia.android.domain.work.KnowledgeBatchResult
import org.astravia.android.domain.work.KnowledgeChange
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.desktop_knowledge_title
import org.astravia.android.domain.remote.DesktopSettingsClient
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.delete
import org.astravia.android.resources.files_share
import org.astravia.android.resources.knowledge_base_name
import org.astravia.android.resources.knowledge_batch_select
import org.astravia.android.resources.knowledge_batch_load_failed
import org.astravia.android.resources.knowledge_batch_refresh
import org.astravia.android.resources.knowledge_delete_confirm
import org.astravia.android.resources.knowledge_empty
import org.astravia.android.resources.knowledge_new_base
import org.astravia.android.resources.knowledge_offline
import org.astravia.android.resources.knowledge_rename
import org.astravia.android.resources.knowledge_retry_failed
import org.astravia.android.resources.knowledge_scan
import org.astravia.android.resources.knowledge_scanning
import org.astravia.android.resources.knowledge_status_failed
import org.astravia.android.resources.knowledge_status_processed
import org.astravia.android.resources.knowledge_status_stale
import org.astravia.android.resources.knowledge_status_unprocessed
import org.astravia.android.resources.knowledge_title
import org.astravia.android.resources.knowledge_upload
import org.astravia.android.resources.knowledge_upload_too_large
import org.astravia.android.resources.work_large_file_update
import org.astravia.android.resources.work_error_unknown
import org.astravia.android.resources.files_error_failed
import org.astravia.android.resources.chat_attach_too_many
import org.jetbrains.compose.resources.pluralStringResource
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.resources.knowledge_view_raw
import org.astravia.android.resources.knowledge_view_wiki
import org.astravia.android.resources.resources_items_count
import org.astravia.android.resources.save
import org.astravia.android.ui.chat.MarkdownContent
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.components.AstraviaInfoDialog
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.media.imageBitmapFromBytes
import org.astravia.android.ui.navigation.PlatformBackHandler
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.AttachmentPick
import org.astravia.android.ui.work.rememberAttachmentLaunchers
import org.astravia.android.ui.work.rememberFileExport
import org.astravia.android.ui.work.workColors

@Composable
fun KnowledgeBaseScreen(
    workState: MirrorState,
    onRefresh: () -> Unit,
    onScan: () -> Unit,
    onRetryFailed: () -> Unit = {},
    onCreateBase: (String) -> Unit,
    onRename: (kbId: String, newName: String, relPath: String?, onDone: () -> Unit) -> Unit = { _, _, _, _ -> },
    onUploadFile: (kbId: String, name: String, bytes: ByteArray, onDone: (Boolean) -> Unit) -> Unit = { _, _, _, _ -> },
    onDelete: (kbId: String, relPath: String?, onDone: () -> Unit) -> Unit,
    onListDir: suspend (kbId: String, relPath: String) -> List<RemoteKnowledgeEntry>?,
    onBatch: suspend (KnowledgeBatch) -> KnowledgeBatchResult,
    onRecord: (suspend (String?) -> KnowledgeRecordResult)? = null,
    onReadFile: suspend (kbId: String, relPath: String, wiki: Boolean) -> RemoteKnowledgeReadResponse?,
    onBack: () -> Unit,
    settings: DesktopSettingsClient? = null,
) {
    val supported = workState.paired && workState.online && workState.link.desktop?.knowledge == true
    val scope = rememberCoroutineScope()
    val pairingId = workState.desktop?.pairingId
    val options = supported && workState.link.desktop?.knowledgeSettings == true && settings != null
    var settingsOpen by remember(workState.desktop?.desktopIdentityKey, pairingId, options) { mutableStateOf(false) }
    if (settingsOpen && settings != null) KnowledgeSettingsDialog(settings, onRefresh) { settingsOpen = false }
    val batchEnabled = supported && workState.link.desktop?.knowledgeBatch == true
    var selectedBase by remember(pairingId) { mutableStateOf<RemoteKnowledgeBase?>(null) }
    var currentRelPath by remember(pairingId) { mutableStateOf("") }
    val directory = remember(pairingId, selectedBase?.id, currentRelPath, batchEnabled) {
        KnowledgeDirectoryState(pairingId.takeIf { batchEnabled }, selectedBase?.id.orEmpty(), currentRelPath)
    }
    val entries = directory.entries
    var refreshKey by remember(pairingId) { mutableStateOf(0) }
    var createOpen by remember(pairingId) { mutableStateOf(false) }
    var renamingTarget by remember(pairingId) { mutableStateOf<Triple<String, String?, String>?>(null) }
    var deletingTarget by remember(pairingId) { mutableStateOf<Pair<String, String?>?>(null) }
    var previewEntry by remember(pairingId) { mutableStateOf<RemoteKnowledgeEntry?>(null) }
    var uploadError by remember(pairingId) { mutableStateOf<String?>(null) }
    val tooLarge = stringResource(Res.string.knowledge_upload_too_large)
    val needsUpdate = stringResource(Res.string.work_large_file_update)
    val uploadFailed = stringResource(Res.string.work_error_unknown)
    val readFailed = stringResource(Res.string.files_error_failed)
    val tooMany = pluralStringResource(Res.plurals.chat_attach_too_many, PromptDraft.MAX_ATTACHMENTS, PromptDraft.MAX_ATTACHMENTS)

    val launchers =
        rememberAttachmentLaunchers { pick ->
            val kb = selectedBase ?: return@rememberAttachmentLaunchers
            when (pick) {
                is AttachmentPick.Picked -> {
                    pick.attachments.forEach { att ->
                        when {
                            att.data.size > PromptDraft.MAX_ATTACHMENT_BYTES -> uploadError = tooLarge
                            att.data.size > RemoteApi.MAX_UPLOAD_BYTES && workState.link.desktop?.chunkedUploads != true -> uploadError = needsUpdate
                            else -> onUploadFile(kb.id, att.name, att.data) { uploaded ->
                                if (!uploaded) uploadError = uploadFailed
                                else if (selectedBase?.id == kb.id) refreshKey++
                            }
                        }
                    }
                }
                is AttachmentPick.TooLarge -> uploadError = tooLarge
                AttachmentPick.ReadFailed -> uploadError = readFailed
                AttachmentPick.TooMany -> uploadError = tooMany
                else -> Unit
            }
        }

    LaunchedEffect(pairingId, supported) { if (supported) onRefresh() }
    LaunchedEffect(directory, supported, refreshKey) {
        if (supported && selectedBase != null) directory.load(onListDir)
    }
    val back: () -> Unit = {
        when {
            directory.selecting -> directory.choose(false)
            selectedBase != null && currentRelPath.isNotEmpty() -> currentRelPath = currentRelPath.substringBeforeLast('/', "")
            selectedBase != null -> selectedBase = null
            else -> onBack()
        }
    }
    PlatformBackHandler(enabled = selectedBase != null) { if (!directory.working) back() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back, enabled = !directory.working) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back)) }
            Text(selectedBase?.name ?: stringResource(Res.string.knowledge_title), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (supported) {
                if (selectedBase == null) {
                    if (options) {
                        IconButton(onClick = { settingsOpen = true }, modifier = Modifier.testTag("knowledge.settings")) {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(Res.string.desktop_knowledge_title))
                        }
                    }
                    IconButton(onClick = onRetryFailed) { Icon(Icons.Outlined.Replay, contentDescription = stringResource(Res.string.knowledge_retry_failed)) }
                    IconButton(onClick = onScan) { Icon(Icons.Filled.Refresh, contentDescription = stringResource(Res.string.knowledge_scan)) }
                    IconButton(onClick = { createOpen = true }) { Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.knowledge_new_base)) }
                } else if (directory.selecting) {
                    TextButton(onClick = { directory.choose(false) }, enabled = !directory.working, modifier = Modifier.testTag("knowledge.cancel")) {
                        Text(stringResource(Res.string.cancel))
                    }
                } else {
                    if (batchEnabled && directory.selectable.isNotEmpty()) {
                        TextButton(onClick = { directory.choose(true) }, enabled = directory.canManage, modifier = Modifier.testTag("knowledge.select")) {
                            Text(stringResource(Res.string.knowledge_batch_select))
                        }
                    }
                    IconButton(onClick = { launchers.files() }, enabled = !directory.working) { Icon(Icons.Filled.UploadFile, contentDescription = stringResource(Res.string.knowledge_upload)) }
                    IconButton(onClick = onScan, enabled = !directory.working) { Icon(Icons.Filled.Refresh, contentDescription = stringResource(Res.string.knowledge_scan)) }
                    IconButton(onClick = { refreshKey++ }, enabled = !directory.loading && !directory.working, modifier = Modifier.testTag("knowledge.refresh")) {
                        Icon(Icons.Outlined.Replay, contentDescription = stringResource(Res.string.knowledge_batch_refresh))
                    }
                }
            }
        }

        if (supported && !directory.selecting && workState.link.desktop?.knowledgeRecords == true && onRecord != null) {
            KnowledgeRecordsLink(pairingId, onRecord)
        }

        when {
            !supported -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.knowledge_offline), color = MaterialTheme.astraviaExtra.secondaryText) }
            selectedBase == null -> {
                if (workState.loadingKnowledge && workState.knowledgeBases.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else if (workState.knowledgeBases.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.knowledge_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (workState.knowledgeProcessing) {
                            item(key = "processing") {
                                Text(stringResource(Res.string.knowledge_scanning), color = MaterialTheme.astraviaExtra.accentBlue, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 6.dp))
                            }
                        }
                        items(workState.knowledgeBases, key = { it.id }) { base ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                                    selectedBase = base
                                    currentRelPath = ""
                                },
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    SettingsIconBadge(Icons.Outlined.LibraryBooks, MouliBadgeColors.Teal, size = 38.dp)
                                    Column(Modifier.weight(1f)) {
                                        Text(base.name, style = MaterialTheme.typography.titleSmall)
                                        Text(stringResource(Res.string.resources_items_count, base.fileCount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.astraviaExtra.secondaryText)
                                    }
                                    if (!base.isDefault) {
                                        IconButton(onClick = { renamingTarget = Triple(base.id, null, base.name) }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(Res.string.knowledge_rename), modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { deletingTarget = base.id to null }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(Res.string.delete), tint = MaterialTheme.workColors.red)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                if (directory.working || (directory.loading && entries.isNotEmpty())) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (directory.loadFailed) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.knowledge_batch_load_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        TextButton(onClick = { refreshKey++ }, enabled = !directory.loading, modifier = Modifier.testTag("knowledge.retry")) {
                            Text(stringResource(Res.string.knowledge_batch_refresh))
                        }
                    }
                }
                KnowledgeDirectoryNotice(directory)
                if (directory.selecting) KnowledgeSelectionBar(directory)
                if (directory.loading && entries.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else if (entries.isEmpty() && !directory.loadFailed) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.knowledge_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(entries, key = { it.id }) { entry ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(
                                    if (directory.selecting) {
                                        Modifier.testTag("knowledge.pick.${entry.id}").toggleable(
                                            value = entry in directory.selected,
                                            role = Role.Checkbox,
                                            enabled = directory.canManage && entry.revision != null,
                                            onValueChange = { directory.toggle(entry) },
                                        )
                                    } else {
                                        Modifier.clickable(enabled = !directory.working) {
                                            if (entry.isDirectory) currentRelPath = entry.id else previewEntry = entry
                                        }
                                    },
                                ),
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (directory.selecting) {
                                        Checkbox(checked = entry in directory.selected, onCheckedChange = null, enabled = directory.canManage && entry.revision != null)
                                    }
                                    Icon(
                                        if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                        contentDescription = null,
                                        tint = if (entry.isDirectory) MaterialTheme.astraviaExtra.accentBlue else MaterialTheme.astraviaExtra.secondaryText,
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(entry.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (!entry.isDirectory) {
                                            Text(
                                                text =
                                                    stringResource(
                                                        when (entry.status) {
                                                            "processed" -> Res.string.knowledge_status_processed
                                                            "stale" -> Res.string.knowledge_status_stale
                                                            "failed" -> Res.string.knowledge_status_failed
                                                            else -> Res.string.knowledge_status_unprocessed
                                                        },
                                                    ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.astraviaExtra.secondaryText,
                                            )
                                        }
                                    }
                                    if (entry.hasWiki) {
                                        Box(Modifier.background(MaterialTheme.astraviaExtra.accentBlue.copy(alpha = 0.14f), RoundedCornerShape(999.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                            Text(stringResource(Res.string.knowledge_view_wiki), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.astraviaExtra.accentBlue)
                                        }
                                    }
                                    if (!directory.selecting) {
                                        IconButton(onClick = { renamingTarget = Triple(selectedBase!!.id, entry.id, entry.name) }, enabled = !directory.working) {
                                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(Res.string.knowledge_rename), modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                if (batchEnabled) directory.prepare(KnowledgeChange.DeleteEntries, entry)
                                                else deletingTarget = selectedBase!!.id to entry.id
                                            },
                                            enabled = !directory.working && (!batchEnabled || (directory.canManage && entry.revision != null)),
                                        ) {
                                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(Res.string.delete), tint = MaterialTheme.workColors.red, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    directory.pending?.let { batch ->
        KnowledgeBatchDialog(batch, cancel = directory::cancel, confirm = {
            scope.launch { directory.confirm(onBatch, onListDir, onRefresh) }
        })
    }

    uploadError?.let { message ->
        AstraviaInfoDialog(
            title = stringResource(Res.string.knowledge_upload),
            message = message,
            onDismiss = { uploadError = null },
        )
    }

    if (createOpen) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { createOpen = false },
            title = { Text(stringResource(Res.string.knowledge_new_base)) },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(Res.string.knowledge_base_name)) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { onCreateBase(name.trim()); createOpen = false }) {
                    Text(stringResource(Res.string.save))
                }
            },
            dismissButton = { TextButton(onClick = { createOpen = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    renamingTarget?.let { (kbId, relPath, currentName) ->
        var draft by remember(kbId, relPath, currentName) { mutableStateOf(currentName) }
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text(stringResource(Res.string.knowledge_rename)) },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text(stringResource(Res.string.knowledge_base_name)) }, singleLine = true) },
            confirmButton = {
                TextButton(
                    enabled = draft.isNotBlank(),
                    onClick = {
                        onRename(kbId, draft.trim(), relPath) {
                            selectedBase?.let { kb ->
                                if (relPath != null && kb.id == kbId) {
                                    refreshKey++
                                }
                            }
                        }
                        renamingTarget = null
                    },
                ) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renamingTarget = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    deletingTarget?.let { (kbId, relPath) ->
        AstraviaConfirmDialog(
            title = relPath ?: kbId,
            message = stringResource(Res.string.knowledge_delete_confirm),
            confirmLabel = stringResource(Res.string.delete),
            onConfirm = {
                onDelete(kbId, relPath) {
                    if (relPath == null && selectedBase?.id == kbId) {
                        selectedBase = null
                    } else if (relPath != null && selectedBase?.id == kbId) {
                        refreshKey++
                    }
                }
                deletingTarget = null
            },
            onDismiss = { deletingTarget = null },
        )
    }

    previewEntry?.let { entry ->
        val kb = selectedBase
        if (kb != null) {
            val export = rememberFileExport()
            var showWiki by remember(entry.id) { mutableStateOf(entry.hasWiki) }
            var loaded by remember(entry.id, showWiki) { mutableStateOf<RemoteKnowledgeReadResponse?>(null) }
            var loading by remember(entry.id, showWiki) { mutableStateOf(true) }
            LaunchedEffect(entry.id, showWiki) {
                loading = true
                loaded = onReadFile(kb.id, entry.id, showWiki)
                loading = false
            }
            val file = loaded
            val bytes = remember(file) { file?.decodeBytes() }
            val image = remember(bytes, loaded) { if (loaded?.mimeType?.startsWith("image/") == true && bytes != null) imageBitmapFromBytes(bytes) else null }
            Dialog(onDismissRequest = { previewEntry = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground).statusBarsPadding().navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { previewEntry = null }) { Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close)) }
                        Text(entry.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (bytes != null && file != null) {
                            IconButton(onClick = { scope.launch { export.share(file.name, file.mimeType, bytes) } }) {
                                Icon(Icons.Filled.Share, contentDescription = stringResource(Res.string.files_share))
                            }
                        }
                    }
                    if (entry.hasWiki) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Picker(
                                options =
                                    listOf(
                                        Segment(stringResource(Res.string.knowledge_view_wiki), showWiki, "kb.wiki") { showWiki = true },
                                        Segment(stringResource(Res.string.knowledge_view_raw), !showWiki, "kb.raw") { showWiki = false },
                                    ),
                            )
                        }
                    }
                    when {
                        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        image != null -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), contentAlignment = Alignment.Center) {
                            Image(bitmap = image, contentDescription = entry.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                        }
                        bytes != null && (loaded?.isWiki == true || loaded?.mimeType?.startsWith("text/") == true || entry.name.endsWith(".md", true) || entry.name.endsWith(".txt", true) || entry.name.endsWith(".json", true)) -> {
                            val text = remember(bytes) { bytes.decodeToString() }
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                                if (loaded?.isWiki == true || entry.name.endsWith(".md", ignoreCase = true)) {
                                    MarkdownContent(text)
                                } else {
                                    Text(text, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                                }
                            }
                        }
                        bytes != null && file != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { scope.launch { export.share(file.name, file.mimeType, bytes) } }) {
                                Text(stringResource(Res.string.files_share))
                            }
                        }
                    }
                }
            }
        }
    }
}
