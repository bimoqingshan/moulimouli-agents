package org.astravia.android.ui.settings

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudConversationSummary
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.domain.remote.RemoteSessionSearch
import org.astravia.android.domain.remote.SearchFilters
import org.astravia.android.resources.session_tags_filter
import org.astravia.android.resources.session_tags_clear
import org.astravia.android.resources.session_tags_more
import org.astravia.android.resources.session_tags_search_failed
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.work.desktopSearchHits
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.close
import org.astravia.android.resources.cloud_chat_untitled
import org.astravia.android.resources.search_empty_prompt
import org.astravia.android.resources.search_no_results
import org.astravia.android.resources.search_computer_failed
import org.astravia.android.resources.search_computer_more
import org.astravia.android.resources.search_computer_limit
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.search_placeholder
import org.astravia.android.resources.search_tab_all
import org.astravia.android.resources.search_tab_cloud
import org.astravia.android.resources.search_tab_computer
import org.astravia.android.resources.search_tab_projects
import org.astravia.android.resources.search_title
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.design.withUniqueKeys
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.theme.astraviaExtra

private enum class SearchTab { All, Cloud, Computer, Projects }

private sealed interface SearchHit {
    val key: String

    data class Cloud(val conv: CloudConversationSummary) : SearchHit {
        override val key: String = "cloud:${conv.id}"
    }

    data class Session(val session: RemoteSessionSummary, val snippet: String) : SearchHit {
        override val key: String = "session:${session.id}"
    }

    data class Project(val project: RemoteProjectSummary) : SearchHit {
        override val key: String = "project:${project.cwd}"
    }
}

@Composable
fun GlobalSearchScreen(
    conversations: List<CloudConversationSummary>,
    sessions: List<RemoteSessionSummary>,
    projects: List<RemoteProjectSummary>,
    onBack: () -> Unit,
    onOpenCloudConversation: (String) -> Unit,
    onOpenDesktopSession: (String) -> Unit,
    onOpenProject: (String) -> Unit,
    desktopId: String? = null,
    onSearchDesktop: suspend (String, String, SearchFilters, String?) -> RemoteSessionSearch? = { _, _, _, _ -> null },
    advancedSearch: Boolean = false,
    onTags: TagRequest? = null,
) {
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(SearchTab.All) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val term = query.trim()
    val includesDesktop = tab == SearchTab.All || tab == SearchTab.Computer
    val advanced = desktopId != null && includesDesktop && advancedSearch
    var selected by remember(desktopId) { mutableStateOf(SearchFilters()) }
    var openFilters by remember(desktopId) { mutableStateOf(false) }
    val filters = if (advanced) selected else SearchFilters()
    if (openFilters && desktopId != null) {
        SessionTagsDialog(
            desktopId = desktopId, onTags = onTags, projects = projects, initial = selected,
            onApply = { selected = it }, onDismiss = { openFilters = false },
        )
    }
    val target = desktopId?.takeIf { (term.isNotEmpty() || filters.active) && includesDesktop }
    val tooLong = target != null && term.length > RemoteSessionSearch.QUERY_LIMIT
    // A page belongs to one query and one computer. Failed paging keeps the previous results.
    var request by remember(term, target, filters) { mutableStateOf(0) }
    var remote by remember(term, target, filters) { mutableStateOf<RemoteSessionSearch?>(null) }
    var searching by remember(term, target, filters, request) { mutableStateOf(target != null && !tooLong) }
    var failed by remember(term, target, filters, request) { mutableStateOf(false) }
    LaunchedEffect(term, target, filters, request) {
        if (target != null && !tooLong) {
            if (request == 0) delay(300)
            val previous = remote?.results.orEmpty()
            val page = onSearchDesktop(term, target, filters, previous.lastOrNull()?.session?.id)
            if (page == null) failed = true else {
                val combined = (previous + page.results).distinctBy { it.session.id }
                remote = RemoteSessionSearch(combined, page.hasMore && combined.size > previous.size)
            }
            searching = false
        }
    }

    val hits =
        remember(query, tab, conversations, sessions, projects, remote, filters) {
            val q = query.trim().lowercase()
            if (q.isEmpty() && !filters.active) return@remember emptyList<SearchHit>()
            buildList {
                if (!filters.active && q.isNotEmpty() && (tab == SearchTab.All || tab == SearchTab.Cloud)) {
                    conversations.filter {
                        it.title.lowercase().contains(q) || it.lastMessagePreview.lowercase().contains(q)
                    }.forEach { add(SearchHit.Cloud(it)) }
                }
                if (tab == SearchTab.All || tab == SearchTab.Computer) {
                    (if (filters.active) remote?.results.orEmpty() else desktopSearchHits(term, sessions, remote)).forEach { add(SearchHit.Session(it.session, it.snippet)) }
                }
                if (!filters.active && q.isNotEmpty() && (tab == SearchTab.All || tab == SearchTab.Projects)) {
                    projects.filter {
                        !it.isConversation && (it.name.lowercase().contains(q) || it.cwd.lowercase().contains(q))
                    }.forEach { add(SearchHit.Project(it)) }
                }
            }
        }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.astraviaExtra.pageBackground)
            .statusBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
            }
            Text(
                stringResource(Res.string.search_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(Res.string.search_placeholder)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).testTag("search.query"),
            )
            Picker(
                listOf(
                    Segment(stringResource(Res.string.search_tab_all), tab == SearchTab.All, "search.all") { tab = SearchTab.All },
                    Segment(stringResource(Res.string.search_tab_cloud), tab == SearchTab.Cloud, "search.cloud") { tab = SearchTab.Cloud },
                    Segment(stringResource(Res.string.search_tab_computer), tab == SearchTab.Computer, "search.computer") { tab = SearchTab.Computer },
                    Segment(stringResource(Res.string.search_tab_projects), tab == SearchTab.Projects, "search.projects") { tab = SearchTab.Projects },
                ),
            )
        }

        if (advanced) {
            Row {
                TextButton(onClick = { openFilters = true }, modifier = Modifier.testTag("search.filters")) {
                    Text(stringResource(Res.string.session_tags_filter))
                }
                if (selected.active) TextButton(onClick = { selected = SearchFilters() }) {
                    Text(stringResource(Res.string.session_tags_clear))
                }
            }
        }
        when {
            searching -> LinearProgressIndicator(Modifier.fillMaxWidth().testTag("search.loading"))
            failed -> Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(if (filters.active || remote != null) Res.string.session_tags_search_failed else Res.string.search_computer_failed), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { request++ }, modifier = Modifier.testTag("search.retry")) {
                    Text(stringResource(Res.string.files_retry))
                }
            }
            tooLong || (!advanced && remote?.hasMore == true) -> Text(
                if (tooLong) stringResource(Res.string.search_computer_limit, RemoteSessionSearch.QUERY_LIMIT)
                else stringResource(Res.string.search_computer_more, RemoteSessionSearch.LIMIT),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        when {
            query.isBlank() && !filters.active -> {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(Res.string.search_empty_prompt),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            hits.isEmpty() && (searching || failed || tooLong) -> Unit
            hits.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(Res.string.search_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding().testTag("search.results"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val keyedHits = hits.withUniqueKeys { it.key }
                    items(keyedHits, key = { it.first }) { (_, hit) ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        when (hit) {
                                            is SearchHit.Cloud -> onOpenCloudConversation(hit.conv.id)
                                            is SearchHit.Session -> onOpenDesktopSession(hit.session.id)
                                            is SearchHit.Project -> onOpenProject(hit.project.cwd)
                                        }
                                    },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                when (hit) {
                                    is SearchHit.Cloud -> {
                                        SettingsIconBadge(Icons.Outlined.ChatBubbleOutline, MouliBadgeColors.Blue, size = 34.dp)
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                hit.conv.title.ifBlank { stringResource(Res.string.cloud_chat_untitled) },
                                                fontSize = 15.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (hit.conv.lastMessagePreview.isNotBlank()) {
                                                Text(
                                                    hit.conv.lastMessagePreview,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    is SearchHit.Session -> {
                                        SettingsIconBadge(Icons.Outlined.DesktopWindows, MouliBadgeColors.Teal, size = 34.dp)
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                hit.session.title.ifBlank { hit.session.preview.orEmpty() }.ifBlank { stringResource(Res.string.cloud_chat_untitled) },
                                                fontSize = 15.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (hit.snippet.isNotBlank()) {
                                                Text(
                                                    hit.snippet,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 3,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text(
                                                hit.session.projectName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    is SearchHit.Project -> {
                                        SettingsIconBadge(Icons.Outlined.Folder, MouliBadgeColors.Orange, size = 34.dp)
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                hit.project.name,
                                                fontSize = 15.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                hit.project.cwd,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (advanced && remote?.hasMore == true && !failed) {
                        item {
                            TextButton(enabled = !searching, onClick = { request++ }, modifier = Modifier.testTag("search.more")) {
                                Text(stringResource(Res.string.session_tags_more))
                            }
                        }
                    }
                }
            }
        }
    }
}
