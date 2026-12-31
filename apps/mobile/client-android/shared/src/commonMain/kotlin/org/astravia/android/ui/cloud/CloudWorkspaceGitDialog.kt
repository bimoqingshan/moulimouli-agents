package org.astravia.android.ui.cloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.astravia.android.domain.cloud.CLOUD_GIT_BUNDLE_NAME
import org.astravia.android.domain.cloud.CLOUD_GIT_BUNDLE_TYPE
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudGitChange
import org.astravia.android.domain.cloud.CloudGitChangeDetail
import org.astravia.android.domain.cloud.CloudGitCommit
import org.astravia.android.domain.cloud.CloudGitCommitDetail
import org.astravia.android.domain.cloud.CloudGitStatus
import org.astravia.android.domain.cloud.CloudWorkspaceGit
import org.astravia.android.domain.cloud.validCloudCommitMessage
import org.astravia.android.domain.work.FileText
import org.astravia.android.ui.work.FileExport
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_files_back
import org.astravia.android.resources.cloud_files_refresh
import org.astravia.android.resources.cloud_files_share
import org.astravia.android.resources.cloud_git_added
import org.astravia.android.resources.cloud_git_blocked_path
import org.astravia.android.resources.cloud_git_blocked_size
import org.astravia.android.resources.cloud_git_after
import org.astravia.android.resources.cloud_git_before
import org.astravia.android.resources.cloud_git_clear
import org.astravia.android.resources.cloud_git_commit
import org.astravia.android.resources.cloud_git_commit_action
import org.astravia.android.resources.cloud_git_committed
import org.astravia.android.resources.cloud_git_conflict
import org.astravia.android.resources.cloud_git_deleted
import org.astravia.android.resources.cloud_git_empty
import org.astravia.android.resources.cloud_git_entry
import org.astravia.android.resources.cloud_git_excluded
import org.astravia.android.resources.cloud_git_export
import org.astravia.android.resources.cloud_git_export_confirm
import org.astravia.android.resources.cloud_git_export_failed
import org.astravia.android.resources.cloud_git_failure
import org.astravia.android.resources.cloud_git_first
import org.astravia.android.resources.cloud_git_head
import org.astravia.android.resources.cloud_git_history
import org.astravia.android.resources.cloud_git_invalid
import org.astravia.android.resources.cloud_git_message
import org.astravia.android.resources.cloud_git_message_hint
import org.astravia.android.resources.cloud_git_modified
import org.astravia.android.resources.cloud_git_not_found
import org.astravia.android.resources.cloud_git_restore
import org.astravia.android.resources.cloud_git_review
import org.astravia.android.resources.cloud_git_title
import org.astravia.android.resources.cloud_git_too_large
import org.astravia.android.resources.cloud_git_uncommitted

private enum class GitAction { Commit, Export }

@Composable
internal fun CloudWorkspaceGitDialog(
    git: CloudWorkspaceGit, spaceName: String, export: FileExport, onRestore: (String) -> Unit, onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<CloudGitStatus?>(null) }
    var history by remember { mutableStateOf<CloudGitCommitDetail?>(null) }
    var detail by remember { mutableStateOf<CloudGitChangeDetail?>(null) }
    var action by remember { mutableStateOf<GitAction?>(null) }
    var message by remember { mutableStateOf("") }
    var committed by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<StringResource?>(null) }
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                error = when ((e as? CloudApiException)?.statusCode) {
                    400 -> Res.string.cloud_git_invalid
                    404 -> Res.string.cloud_git_not_found
                    409 -> Res.string.cloud_git_conflict
                    413 -> Res.string.cloud_git_too_large
                    else -> Res.string.cloud_git_failure
                }
            } finally {
                busy = false
            }
        }
    }
    fun refresh() = perform {
        committed = null
        status = null
        status = git.status()
    }
    LaunchedEffect(git) { refresh() }
    val page = status
    val entry = history
    val change = detail
    fun back() {
        if (busy) return
        error = null
        when {
            change != null -> detail = null
            entry != null -> history = null
            else -> onDismiss()
        }
    }
    val root = entry == null && change == null
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::back, enabled = !busy, modifier = Modifier.testTag("cloud.git.back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(Res.string.cloud_files_back))
                    }
                    Text(stringResource(Res.string.cloud_git_title) + " · " + spaceName,
                        Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    if (root) IconButton(onClick = ::refresh, enabled = !busy, modifier = Modifier.testTag("cloud.git.refresh")) {
                        Icon(Icons.Outlined.Refresh, stringResource(Res.string.cloud_files_refresh))
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(stringResource(it), Modifier.testTag("cloud.git.problem"), color = MaterialTheme.colorScheme.error) }
                if (root) committed?.let {
                    Text(stringResource(Res.string.cloud_git_committed, it.take(8)), Modifier.testTag("cloud.git.saved"))
                }
                when {
                    change != null -> GitChangeView(change, if (entry == null) null else onRestore)
                    page != null -> key(entry?.commit?.oid) {
                        val ready = !busy && error != Res.string.cloud_git_conflict
                        LazyColumn(Modifier.testTag("cloud.git.list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (entry == null) {
                                item {
                                    Text(if (page.head.isEmpty()) stringResource(Res.string.cloud_git_first)
                                        else stringResource(Res.string.cloud_git_head, page.head.take(8)), style = MaterialTheme.typography.titleMedium)
                                    Text(stringResource(Res.string.cloud_git_excluded, page.excludedAssets), style = MaterialTheme.typography.bodySmall)
                                }
                                item {
                                    if (page.blockedReason == null) Button(onClick = { action = GitAction.Commit }, enabled = ready && page.changes.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth().testTag("cloud.git.commit")) {
                                        Text(stringResource(Res.string.cloud_git_commit))
                                    }
                                    TextButton(onClick = { action = GitAction.Export }, enabled = ready && page.head.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth().testTag("cloud.git.export")) {
                                        Text(stringResource(Res.string.cloud_git_export))
                                    }
                                }
                                item {
                                    if (page.blockedReason != null) {
                                        Text(if (page.blockedPath == null) stringResource(Res.string.cloud_git_blocked_size)
                                            else stringResource(Res.string.cloud_git_blocked_path, page.blockedPath),
                                            Modifier.testTag("cloud.git.blocked"), color = MaterialTheme.colorScheme.error)
                                    } else Text(if (page.changes.isEmpty()) stringResource(Res.string.cloud_git_clear)
                                        else stringResource(Res.string.cloud_git_uncommitted, page.changes.size))
                                }
                            } else item { GitCommitLabel(entry.commit) }
                            items(entry?.changes ?: page.changes, key = { "path:" + it.path }) { row ->
                                GitChangeRow(row, ready) {
                                    perform {
                                        val loaded = if (entry == null) git.change(row.path, snapshot = page.snapshot)
                                            else git.change(row.path, oid = entry.commit.oid)
                                        check(loaded.status == row.status && loaded.path == row.path)
                                        detail = loaded
                                    }
                                }
                            }
                            if (entry == null) {
                                item { Text(stringResource(Res.string.cloud_git_history, page.history.size), style = MaterialTheme.typography.titleMedium) }
                                items(page.history, key = { it.oid }) { commit ->
                                    Column(Modifier.fillMaxWidth().testTag("cloud.git.history." + commit.oid)
                                        .clickable(enabled = !busy) { perform { history = git.history(commit.oid) } }.padding(vertical = 10.dp)) {
                                        GitCommitLabel(commit)
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
        val pending = action
        if (pending != null && page != null) {
            val writing = pending == GitAction.Commit
            val dismiss = { action = null }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(stringResource(if (writing) Res.string.cloud_git_commit else Res.string.cloud_git_export)) },
                text = {
                    if (writing) Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.cloud_git_review, page.changes.size))
                        OutlinedTextField(message, { message = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("cloud.git.message"),
                            label = { Text(stringResource(Res.string.cloud_git_message)) },
                            supportingText = { Text(stringResource(Res.string.cloud_git_message_hint)) },
                            isError = message.isNotEmpty() && !validCloudCommitMessage(message))
                    } else Text(stringResource(Res.string.cloud_git_export_confirm, page.head.take(8)))
                },
                confirmButton = {
                    TextButton(enabled = !writing || validCloudCommitMessage(message), modifier = Modifier.testTag("cloud.git.confirm"),
                        onClick = {
                            dismiss()
                            perform {
                                if (writing) {
                                    val result = git.commit(page.snapshot, message.trim())
                                    check(result.parent == page.head && result.changed == page.changes.size)
                                    committed = result.oid
                                    message = ""
                                    status = null
                                    status = git.status()
                                } else {
                                    val bytes = git.bundle(page.head)
                                    if (!export.share(CLOUD_GIT_BUNDLE_NAME, CLOUD_GIT_BUNDLE_TYPE, bytes)) error = Res.string.cloud_git_export_failed
                                }
                            }
                        }) { Text(stringResource(if (writing) Res.string.cloud_git_commit_action else Res.string.cloud_files_share)) }
                },
                dismissButton = { TextButton(onClick = dismiss, modifier = Modifier.testTag("cloud.git.cancel")) { Text(stringResource(Res.string.cancel)) } },
            )
        }
    }
}

@Composable
private fun GitCommitLabel(commit: CloudGitCommit) {
    val timestamp = remember(commit.createdAt) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(commit.createdAt)) }
    Text(commit.message, style = MaterialTheme.typography.titleSmall)
    Text(stringResource(Res.string.cloud_git_entry, commit.sequence, commit.oid.take(8), commit.changed), style = MaterialTheme.typography.bodySmall)
    Text(timestamp, style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun GitChangeRow(change: CloudGitChange, enabled: Boolean, onClick: () -> Unit) {
    val state = when (change.status) {
        "added" -> Res.string.cloud_git_added
        "deleted" -> Res.string.cloud_git_deleted
        else -> Res.string.cloud_git_modified
    }
    Row(Modifier.fillMaxWidth().testTag("cloud.git.path." + change.path).clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(change.path, Modifier.weight(1f))
        Text(stringResource(state), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
    HorizontalDivider()
}

@Composable
private fun GitChangeView(change: CloudGitChangeDetail, onRestore: ((String) -> Unit)?) {
    Text(change.path, style = MaterialTheme.typography.titleSmall)
    val before = remember(change) { change.before?.let { FileText.chunks(it) } }
    val after = remember(change) { change.after?.let { FileText.chunks(it) } }
    LazyColumn(Modifier.testTag("cloud.git.diff")) {
        if (before != null) gitText("before", Res.string.cloud_git_before, change.before.orEmpty(), before, onRestore)
        if (after != null) gitText("after", Res.string.cloud_git_after, change.after.orEmpty(), after, onRestore)
    }
}

private fun LazyListScope.gitText(tag: String, label: StringResource, text: String, chunks: List<String>, onRestore: ((String) -> Unit)?) {
    item {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(label), Modifier.weight(1f).padding(vertical = 12.dp), color = MaterialTheme.colorScheme.primary)
            if (onRestore != null) TextButton(onClick = { onRestore(text) }, modifier = Modifier.testTag("cloud.git.restore." + tag)) {
                Text(stringResource(Res.string.cloud_git_restore))
            }
        }
    }
    items(chunks) { segment ->
        SelectionContainer {
            Text(if (text.isEmpty()) stringResource(Res.string.cloud_git_empty) else segment, fontFamily = FontFamily.Monospace,
                modifier = Modifier.testTag("cloud.git." + tag))
        }
    }
    item { HorizontalDivider(Modifier.padding(vertical = 10.dp)) }
}

