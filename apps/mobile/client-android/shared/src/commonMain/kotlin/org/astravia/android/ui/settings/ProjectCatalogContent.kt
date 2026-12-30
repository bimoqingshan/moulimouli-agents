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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.work.ManagedProject
import org.astravia.android.domain.work.ProjectCatalog
import org.astravia.android.domain.work.ProjectChange
import org.astravia.android.domain.work.ProjectJobKind
import org.astravia.android.domain.work.ProjectRequest
import org.astravia.android.resources.Res
import org.astravia.android.resources.project_tools_actions
import org.astravia.android.resources.project_tools_active
import org.astravia.android.resources.project_tools_add
import org.astravia.android.resources.project_tools_archive
import org.astravia.android.resources.project_tools_archive_hint
import org.astravia.android.resources.project_tools_archived
import org.astravia.android.resources.project_tools_cancel_clone
import org.astravia.android.resources.project_tools_chat
import org.astravia.android.resources.project_tools_choose
import org.astravia.android.resources.project_tools_choose_hint
import org.astravia.android.resources.project_tools_clone
import org.astravia.android.resources.project_tools_clone_hint
import org.astravia.android.resources.project_tools_create
import org.astravia.android.resources.project_tools_empty
import org.astravia.android.resources.project_tools_export_hint
import org.astravia.android.resources.project_tools_export_zip
import org.astravia.android.resources.project_tools_folder
import org.astravia.android.resources.project_tools_git
import org.astravia.android.resources.project_tools_import_hint
import org.astravia.android.resources.project_tools_import_zip
import org.astravia.android.resources.project_tools_name
import org.astravia.android.resources.project_tools_open
import org.astravia.android.resources.project_tools_relative
import org.astravia.android.resources.project_tools_remove
import org.astravia.android.resources.project_tools_remove_hint
import org.astravia.android.resources.project_tools_rename
import org.astravia.android.resources.project_tools_rename_hint
import org.astravia.android.resources.project_tools_unarchive
import org.astravia.android.resources.project_tools_url
import org.astravia.android.ui.theme.astraviaExtra
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ProjectCatalogContent(
    catalog: ProjectCatalog,
    busy: Boolean,
    onSelect: (ManagedProject) -> Unit,
    ask: (ProjectPrompt) -> Unit,
    send: (ProjectRequest) -> Unit,
) {
    val version = catalog.version
    val locked = busy || catalog.job?.active == true
    LazyColumn(
        Modifier.fillMaxSize().testTag("projects.list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            var expanded by remember { mutableStateOf(false) }
            Box {
                Button(onClick = { expanded = true }, enabled = !locked, modifier = Modifier.testTag("projects.add")) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(Res.string.project_tools_add))
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.project_tools_create)) },
                        modifier = Modifier.testTag("projects.create"),
                        onClick = {
                            expanded = false
                            ask(ProjectPrompt(Res.string.project_tools_create, Res.string.project_tools_relative, field = Res.string.project_tools_folder) {
                                ProjectRequest.Manage(version, ProjectChange.Create(it))
                            })
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.project_tools_open)) },
                        modifier = Modifier.testTag("projects.open"),
                        onClick = {
                            expanded = false
                            ask(ProjectPrompt(Res.string.project_tools_open, Res.string.project_tools_relative, field = Res.string.project_tools_folder) {
                                ProjectRequest.Manage(version, ProjectChange.Open(it))
                            })
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.project_tools_choose)) },
                        modifier = Modifier.testTag("projects.choose"),
                        onClick = {
                            expanded = false
                            ask(ProjectPrompt(Res.string.project_tools_choose, Res.string.project_tools_choose_hint) {
                                ProjectRequest.Manage(version, ProjectChange.Choose)
                            })
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.project_tools_import_zip)) },
                        modifier = Modifier.testTag("projects.import"),
                        onClick = {
                            expanded = false
                            ask(ProjectPrompt(Res.string.project_tools_import_zip, Res.string.project_tools_import_hint) {
                                ProjectRequest.Manage(version, ProjectChange.Import)
                            })
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.project_tools_clone)) },
                        modifier = Modifier.testTag("projects.clone"),
                        onClick = {
                            expanded = false
                            ask(ProjectPrompt(Res.string.project_tools_clone, Res.string.project_tools_clone_hint, field = Res.string.project_tools_url) {
                                ProjectRequest.Manage(version, ProjectChange.Clone(it))
                            })
                        },
                    )
                }
            }
        }
        catalog.job?.let { job ->
            item {
                ProjectJobInfo(job)
                if (job.active && job.kind == ProjectJobKind.Clone) {
                    TextButton(
                        onClick = { send(ProjectRequest.Manage(version, ProjectChange.CancelClone(job.id))) },
                        enabled = !busy,
                        modifier = Modifier.testTag("projects.cancelClone"),
                    ) { Text(stringResource(Res.string.project_tools_cancel_clone)) }
                }
            }
        }
        if (catalog.projects.isEmpty()) item { Text(stringResource(Res.string.project_tools_empty)) }
        for (archived in listOf(false, true)) {
            val projects = catalog.projects.filter { it.archived == archived }
            if (projects.isEmpty()) continue
            item {
                Text(
                    stringResource(if (archived) Res.string.project_tools_archived else Res.string.project_tools_active),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(projects, key = { it.id }) { project ->
                ProjectCard(project, version, locked, onSelect, ask, send)
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: ManagedProject,
    version: String,
    busy: Boolean,
    onSelect: (ManagedProject) -> Unit,
    ask: (ProjectPrompt) -> Unit,
    send: (ProjectRequest) -> Unit,
) {
    val id = project.id
    var expanded by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Folder, contentDescription = null)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(project.name, style = MaterialTheme.typography.titleMedium)
                    if (project.name != project.folder) Text(project.folder, color = MaterialTheme.astraviaExtra.secondaryText)
                }
                Box {
                    IconButton(
                        onClick = { expanded = true },
                        enabled = !busy,
                        modifier = Modifier.testTag("projects.actions.$id"),
                    ) { Icon(Icons.Filled.MoreVert, stringResource(Res.string.project_tools_actions)) }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.project_tools_rename)) },
                            modifier = Modifier.testTag("projects.rename"),
                            onClick = {
                                expanded = false
                                ask(ProjectPrompt(
                                    Res.string.project_tools_rename, Res.string.project_tools_rename_hint,
                                    field = Res.string.project_tools_name, initial = project.name,
                                ) { ProjectRequest.Manage(version, ProjectChange.Rename(id, it)) })
                            },
                        )
                        if (project.archived) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.project_tools_unarchive)) },
                                modifier = Modifier.testTag("projects.unarchive"),
                                onClick = {
                                    expanded = false
                                    send(ProjectRequest.Manage(version, ProjectChange.Unarchive(id)))
                                },
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.project_tools_archive)) },
                                modifier = Modifier.testTag("projects.archive"),
                                onClick = {
                                    expanded = false
                                    ask(ProjectPrompt(Res.string.project_tools_archive, Res.string.project_tools_archive_hint, project.name) {
                                        ProjectRequest.Manage(version, ProjectChange.Archive(id))
                                    })
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.project_tools_export_zip)) },
                            modifier = Modifier.testTag("projects.export"),
                            onClick = {
                                expanded = false
                                ask(ProjectPrompt(Res.string.project_tools_export_zip, Res.string.project_tools_export_hint, project.name) {
                                    ProjectRequest.Manage(version, ProjectChange.Export(id))
                                })
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.project_tools_remove), color = MaterialTheme.colorScheme.error) },
                            modifier = Modifier.testTag("projects.remove"),
                            onClick = {
                                expanded = false
                                ask(ProjectPrompt(Res.string.project_tools_remove, Res.string.project_tools_remove_hint, project.name, destructive = true) {
                                    ProjectRequest.Manage(version, ProjectChange.Remove(id))
                                })
                            },
                        )
                    }
                }
            }
            if (!project.archived) {
                OutlinedButton(
                    onClick = { onSelect(project) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("projects.git.$id"),
                ) { Text(stringResource(Res.string.project_tools_git)) }
                TextButton(
                    onClick = { send(ProjectRequest.Manage(version, ProjectChange.Chat(id))) },
                    enabled = !busy,
                    modifier = Modifier.testTag("projects.chat.$id"),
                ) { Text(stringResource(Res.string.project_tools_chat)) }
            }
        }
    }
}
