package org.astravia.android.ui.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import org.astravia.android.domain.remote.RemoteGitStatusEntry
import org.astravia.android.domain.work.FileText
import org.astravia.android.domain.work.GitFileDiff
import org.astravia.android.resources.Res
import org.astravia.android.resources.close
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.panel_git_diff_binary
import org.astravia.android.resources.panel_git_diff_empty
import org.astravia.android.resources.panel_git_diff_failed
import org.astravia.android.resources.panel_git_diff_open
import org.astravia.android.resources.panel_git_diff_partial
import org.astravia.android.resources.panel_git_diff_staged
import org.astravia.android.resources.panel_git_diff_unstaged
import org.astravia.android.resources.panel_git_diff_too_large
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun GitDiffDialog(source: FileSource, entry: RemoteGitStatusEntry, onOpenFile: (() -> Unit)?, onDismiss: () -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    var diff by remember(source, entry, retry) { mutableStateOf<GitFileDiff?>(null) }
    var failed by remember(source, entry, retry) { mutableStateOf(false) }
    LaunchedEffect(source, entry, retry) {
        try {
            diff = source.diff(entry.path)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            failed = true
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding().navigationBarsPadding().testTag("git.diff"),
        ) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("git.diff.close")) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                }
                Text(entry.path, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if ('D' !in entry.status && onOpenFile != null) {
                    TextButton(onClick = onOpenFile, modifier = Modifier.testTag("git.diff.open")) {
                        Text(stringResource(Res.string.panel_git_diff_open))
                    }
                }
            }
            val loaded = diff
            when {
                loaded != null -> GitDiffBody(loaded)
                failed -> Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(Res.string.panel_git_diff_failed))
                    TextButton(onClick = { retry++ }, modifier = Modifier.testTag("git.diff.retry")) {
                        Text(stringResource(Res.string.files_retry))
                    }
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Loading() }
            }
        }
    }
}

@Composable
internal fun GitDiffBody(diff: GitFileDiff) {
    val staged = stringResource(Res.string.panel_git_diff_staged)
    val unstaged = stringResource(Res.string.panel_git_diff_unstaged)
    if (diff.binary) Text(stringResource(Res.string.panel_git_diff_binary), modifier = Modifier.padding(horizontal = 16.dp))
    val empty = diff.staged.isEmpty() && diff.unstaged.isEmpty()
    if (diff.truncated) {
        Text(stringResource(if (empty) Res.string.panel_git_diff_too_large else Res.string.panel_git_diff_partial), color = MaterialTheme.workColors.orange, modifier = Modifier.padding(horizontal = 16.dp))
    }
    if (empty && !diff.binary && !diff.truncated) Text(stringResource(Res.string.panel_git_diff_empty), modifier = Modifier.padding(16.dp))
    if (empty) return
    val stagedPieces = remember(diff) { FileText.chunks(diff.staged) }
    val unstagedPieces = remember(diff) { FileText.chunks(diff.unstaged) }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            if (diff.staged.isNotEmpty()) diffSection(staged, stagedPieces)
            if (diff.unstaged.isNotEmpty()) diffSection(unstaged, unstagedPieces)
        }
    }
}

private fun LazyListScope.diffSection(label: String, pieces: List<String>) {
    item { Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp)) }
    items(pieces) { piece ->
        val colors = MaterialTheme.workColors
        val body = remember(piece, colors) {
            buildAnnotatedString {
                piece.lineSequence().forEachIndexed { index, line ->
                    if (index > 0) append('\n')
                    when (line.firstOrNull()) {
                        '+' -> withStyle(SpanStyle(color = colors.green)) { append(line) }
                        '-' -> withStyle(SpanStyle(color = colors.red)) { append(line) }
                        '@' -> withStyle(SpanStyle(color = colors.orange)) { append(line) }
                        else -> append(line)
                    }
                }
            }
        }
        Text(body, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
    }
}
