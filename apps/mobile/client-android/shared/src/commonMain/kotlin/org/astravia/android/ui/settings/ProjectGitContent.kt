package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.work.GitChange
import org.astravia.android.domain.work.GitFileChange
import org.astravia.android.domain.work.GitWorkspace
import org.astravia.android.domain.work.ManagedProject
import org.astravia.android.domain.work.ManagedWorktree
import org.astravia.android.domain.work.ProjectRequest
import org.astravia.android.resources.Res
import org.astravia.android.resources.project_tools_apply
import org.astravia.android.resources.project_tools_apply_hint
import org.astravia.android.resources.project_tools_branch
import org.astravia.android.resources.project_tools_branch_name
import org.astravia.android.resources.project_tools_changes
import org.astravia.android.resources.project_tools_chat
import org.astravia.android.resources.project_tools_clean
import org.astravia.android.resources.project_tools_commit
import org.astravia.android.resources.project_tools_commit_hint
import org.astravia.android.resources.project_tools_commit_message
import org.astravia.android.resources.project_tools_detached
import org.astravia.android.resources.project_tools_dirty
import org.astravia.android.resources.project_tools_hidden
import org.astravia.android.resources.project_tools_index_blocked
import org.astravia.android.resources.project_tools_limited
import org.astravia.android.resources.project_tools_modified
import org.astravia.android.resources.project_tools_new_branch
import org.astravia.android.resources.project_tools_new_tree
import org.astravia.android.resources.project_tools_pr
import org.astravia.android.resources.project_tools_pr_hint
import org.astravia.android.resources.project_tools_pr_number
import org.astravia.android.resources.project_tools_preview
import org.astravia.android.resources.project_tools_restore
import org.astravia.android.resources.project_tools_restore_hint
import org.astravia.android.resources.project_tools_snapshot
import org.astravia.android.resources.project_tools_stage
import org.astravia.android.resources.project_tools_switch_branch
import org.astravia.android.resources.project_tools_switch_hint
import org.astravia.android.resources.project_tools_tree_hint
import org.astravia.android.resources.project_tools_unborn
import org.astravia.android.resources.project_tools_undo
import org.astravia.android.resources.project_tools_undo_hint
import org.astravia.android.resources.project_tools_unstage
import org.astravia.android.resources.project_tools_worktrees
import org.astravia.android.ui.theme.astraviaExtra
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ProjectGitContent(
    project: ManagedProject,
    git: GitWorkspace,
    busy: Boolean,
    ask: (ProjectPrompt) -> Unit,
    send: (ProjectRequest) -> Unit,
) {
    // A row can stay identical after a commit, but its next action must carry the new index version.
    val change = remember(project.id, git.version) {
        { action: GitChange -> ProjectRequest.Change(project.id, git.version, action) }
    }
    LazyColumn(
        Modifier.fillMaxSize().testTag("git.list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(Res.string.project_tools_branch), style = MaterialTheme.typography.labelLarge)
            Text(git.current ?: stringResource(Res.string.project_tools_detached), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(if (git.dirty) Res.string.project_tools_modified else Res.string.project_tools_clean),
                color = MaterialTheme.astraviaExtra.secondaryText,
                modifier = Modifier.testTag("git.status"),
            )
            if (git.truncated) Text(stringResource(Res.string.project_tools_limited))
            if (git.hasHead) {
                if (git.dirty) Text(stringResource(Res.string.project_tools_dirty), style = MaterialTheme.typography.bodySmall)
                var expanded by remember { mutableStateOf(false) }
                Box {
                    TextButton(
                        onClick = { expanded = true },
                        enabled = !busy && !git.dirty && git.branches.any { it != git.current },
                        modifier = Modifier.testTag("git.switch"),
                    ) { Text(stringResource(Res.string.project_tools_switch_branch)) }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        git.branches.forEach { branch ->
                            DropdownMenuItem(
                                text = { Text(branch) },
                                enabled = branch != git.current,
                                onClick = {
                                    expanded = false
                                    ask(ProjectPrompt(Res.string.project_tools_switch_branch, Res.string.project_tools_switch_hint, branch) {
                                        change(GitChange.Checkout(branch))
                                    })
                                },
                            )
                        }
                    }
                }
                TextButton(
                    enabled = !busy && !git.dirty,
                    modifier = Modifier.testTag("git.branch"),
                    onClick = {
                        ask(ProjectPrompt(Res.string.project_tools_new_branch, Res.string.project_tools_switch_hint, field = Res.string.project_tools_branch_name) {
                            change(GitChange.Branch(it))
                        })
                    },
                ) { Text(stringResource(Res.string.project_tools_new_branch)) }
            } else {
                Text(stringResource(Res.string.project_tools_unborn))
            }
        }
        item {
            Text(stringResource(Res.string.project_tools_changes), style = MaterialTheme.typography.titleMedium)
            if (git.changes.isEmpty()) Text(stringResource(if (git.dirty) Res.string.project_tools_hidden else Res.string.project_tools_clean))
        }
        items(git.changes, key = { "file:${it.path}" }) { file -> GitFileRow(file, busy) { send(change(it)) } }
        if (git.canCommit) {
            item {
                Button(
                    onClick = {
                        val files = git.changes.filter { it.canUnstage }.joinToString("\n") { it.path }
                        ask(ProjectPrompt(Res.string.project_tools_commit, Res.string.project_tools_commit_hint, files, Res.string.project_tools_commit_message) {
                            change(GitChange.Commit(it))
                        })
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("git.commit"),
                ) { Text(stringResource(Res.string.project_tools_commit)) }
            }
        } else if (git.changes.any { it.canUnstage }) {
            item { Text(stringResource(Res.string.project_tools_index_blocked)) }
        }
        item {
            Text(stringResource(Res.string.project_tools_worktrees), style = MaterialTheme.typography.titleMedium)
            TextButton(
                enabled = !busy && git.hasHead,
                modifier = Modifier.testTag("git.newTree"),
                onClick = {
                    ask(ProjectPrompt(Res.string.project_tools_new_tree, Res.string.project_tools_tree_hint, field = Res.string.project_tools_branch_name) {
                        change(GitChange.Worktree(it))
                    })
                },
            ) { Text(stringResource(Res.string.project_tools_new_tree)) }
            TextButton(
                enabled = !busy && git.hasHead,
                modifier = Modifier.testTag("git.pullRequest"),
                onClick = {
                    ask(ProjectPrompt(Res.string.project_tools_pr, Res.string.project_tools_pr_hint, field = Res.string.project_tools_pr_number) { input ->
                        input.toIntOrNull()?.takeIf { it > 0 }?.let { change(GitChange.PullRequest(it)) }
                    })
                },
            ) { Text(stringResource(Res.string.project_tools_pr)) }
            git.job?.let { ProjectJobInfo(it) }
        }
        items(git.worktrees, key = { "tree:${it.id}" }) { tree ->
            WorktreeRow(tree, busy, git.dirty, change, ask, send)
        }
    }
}

@Composable
private fun GitFileRow(file: GitFileChange, busy: Boolean, select: (GitChange) -> Unit) {
    val path = file.path
    Surface(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("${file.status}  $path", fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
            TextButton(
                enabled = !busy,
                onClick = { select(GitChange.Preview(path)) },
                modifier = Modifier.testTag("git.preview.$path"),
            ) { Text(stringResource(Res.string.project_tools_preview)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (file.canStage) OutlinedButton(
                    enabled = !busy,
                    onClick = { select(GitChange.Stage(path)) },
                    modifier = Modifier.testTag("git.stage.$path"),
                ) { Text(stringResource(Res.string.project_tools_stage)) }
                if (file.canUnstage) OutlinedButton(
                    enabled = !busy,
                    onClick = { select(GitChange.Unstage(path)) },
                    modifier = Modifier.testTag("git.unstage.$path"),
                ) { Text(stringResource(Res.string.project_tools_unstage)) }
            }
        }
    }
}

@Composable
private fun WorktreeRow(
    tree: ManagedWorktree,
    busy: Boolean,
    dirty: Boolean,
    change: (GitChange) -> ProjectRequest,
    ask: (ProjectPrompt) -> Unit,
    send: (ProjectRequest) -> Unit,
) {
    fun confirm(title: StringResource, hint: StringResource, action: GitChange) {
        ask(ProjectPrompt(title, hint, tree.name) { change(action) })
    }
    Surface(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(tree.name, style = MaterialTheme.typography.titleMedium)
            if (tree.snapshot) {
                Text(stringResource(Res.string.project_tools_snapshot), style = MaterialTheme.typography.bodySmall)
                TextButton(
                    enabled = !busy,
                    modifier = Modifier.testTag("git.restore.${tree.id}"),
                    onClick = { confirm(Res.string.project_tools_restore, Res.string.project_tools_restore_hint, GitChange.Restore(tree.id)) },
                ) { Text(stringResource(Res.string.project_tools_restore)) }
            } else {
                TextButton(
                    enabled = !busy,
                    modifier = Modifier.testTag("git.chat.${tree.id}"),
                    onClick = { send(change(GitChange.Chat(tree.id))) },
                ) { Text(stringResource(Res.string.project_tools_chat)) }
                TextButton(
                    enabled = !busy && !dirty,
                    modifier = Modifier.testTag("git.apply.${tree.id}"),
                    onClick = { confirm(Res.string.project_tools_apply, Res.string.project_tools_apply_hint, GitChange.Apply(tree.id)) },
                ) { Text(stringResource(Res.string.project_tools_apply)) }
                if (tree.undoable) TextButton(
                    enabled = !busy,
                    modifier = Modifier.testTag("git.undo.${tree.id}"),
                    onClick = { confirm(Res.string.project_tools_undo, Res.string.project_tools_undo_hint, GitChange.Undo(tree.id)) },
                ) { Text(stringResource(Res.string.project_tools_undo)) }
            }
        }
    }
}
