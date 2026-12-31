package org.astravia.android.ui.work

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.remote.RemoteSessionState
import org.astravia.android.ui.home.worktreeLabel
import org.astravia.android.domain.work.ChatBlock
import org.astravia.android.domain.work.ChatTurns
import org.astravia.android.domain.work.containsHit
import org.astravia.android.domain.remote.TimelineHit
import org.astravia.android.domain.work.MirrorError
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ModelChoice
import org.astravia.android.domain.work.ProjectReferenceScope
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.work.ReplyLink
import org.astravia.android.domain.work.canManageQueue
import org.astravia.android.domain.work.canFollowUp
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.ui.settings.SessionAutomationEditor
import org.astravia.android.ui.settings.ScheduleChatItem
import org.astravia.android.resources.Res
import org.astravia.android.resources.chat_export_title
import org.astravia.android.resources.chat_export_picker
import org.astravia.android.resources.timeline_title
import org.astravia.android.resources.terminal_title
import org.astravia.android.resources.diagnostics_title
import org.astravia.android.resources.session_tags_title
import org.astravia.android.ui.settings.SessionTagsDialog
import org.astravia.android.resources.chat_compacted
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import org.astravia.android.resources.chat_quick_image
import org.astravia.android.resources.chat_quick_image_draft
import org.astravia.android.resources.chat_quick_ppt
import org.astravia.android.resources.chat_quick_ppt_draft
import org.astravia.android.resources.chat_quick_video
import org.astravia.android.resources.chat_quick_video_draft
import org.astravia.android.resources.chat_composer_placeholder
import org.astravia.android.resources.chat_loading_history
import org.astravia.android.resources.desktop_load_history
import org.astravia.android.resources.desktop_review_plan
import org.astravia.android.resources.chat_scroll_to_bottom
import org.astravia.android.resources.confirm
import org.astravia.android.resources.files_title
import org.astravia.android.resources.session_compact
import org.astravia.android.resources.chat_more
import org.astravia.android.resources.versions_title
import org.astravia.android.resources.session_retry
import org.astravia.android.resources.unlinked_not_cached
import org.astravia.android.resources.unlinked_readonly
import org.astravia.android.resources.work_unpaired_scan
import org.astravia.android.ui.design.GlassCapsuleButton
import org.astravia.android.ui.design.GlassCircleButton
import org.astravia.android.ui.design.AstraviaMotion
import org.astravia.android.ui.design.edgeFade
import org.astravia.android.ui.shell.DrawerButton
import org.astravia.android.ui.theme.astraviaExtra

/**
 * One desktop session as a chat: its history and live turns, the composer, and
 * the title that switches model and thinking level. `sessionId` may be the local
 * id New Session opened; the mirror resolves it to the desktop's once created.
 */
@Composable
fun SessionScreen(
    sessionId: String,
    state: MirrorState,
    draft: PromptDraft,
    actions: WorkActions,
    onOpenHome: () -> Unit,
    headerActions: @Composable () -> Unit = {},
    onOpenSession: (String) -> Unit = {},
    /** Pairs again, offered while the chat is read-only after an unpairing. */
    onPair: () -> Unit = {},
) {
    // The desktop's id; a chat opened by New Session starts on a local one.
    val id = state.resolve(sessionId)
    // The first prompt of a new session is still on its way to the desktop.
    val starting = state.isStarting(sessionId)
    val transcript = state.transcript(id)
    val active = transcript.sessionState.status.isActive
    val listState = rememberLazyListState()
    val computer = state.desktop?.let { it.desktopIdentityKey to it.pairingId }
    var scheduling by remember(id, computer) { mutableStateOf<RemoteSessionSummary?>(null) }
    val schedulable = if (actions is SessionAutomationActions && !starting) state.session(id)?.takeIf(state::canSchedule) else null
    if (actions is SessionAutomationActions) {
        scheduling?.let { chat -> SessionAutomationEditor(chat, state, actions) { scheduling = null } }
    }
    val outputEnabled = state.online && state.link.desktop?.toolResult == true && !starting
    val outputLoader = remember(id, computer, actions, outputEnabled) {
        if (outputEnabled) ToolOutputLoader { tool -> actions.toolOutput(id, tool) } else null
    }
    val files = remember(sessionId, id, computer) { actions.files(sessionId) }
    // Tools that plugins draw themselves, once the desktop says it serves them (ADR-0173).
    val pluginSource = remember(sessionId) { actions.pluginViewSource(sessionId) }
    val pluginMemory = remember(sessionId) { PluginViewMemory() }
    val shownPluginViews = state.shownPluginViews
    val pluginViews =
        remember(pluginSource, shownPluginViews) {
            if (pluginSource != null && shownPluginViews != null) PluginViewContext(shownPluginViews, pluginSource, pluginMemory) else null
        }
    val viewTools = pluginViews?.views?.toolNames.orEmpty()
    val blocks = remember(transcript.items, active, viewTools) { ChatTurns.build(transcript.items, waiting = active, viewTools = viewTools) }
    val goalsAvailable = state.online && !starting && state.link.desktop?.goalMode == true
    var goalOpen by remember(id, computer, goalsAvailable) { mutableStateOf(false) }
    if (goalOpen) {
        GoalModeDialog(
            snapshot = transcript.goalSnapshot,
            draft = draft,
            onDraftChange = { actions.setDraft(sessionId, it) },
            onDismiss = { goalOpen = false },
            onAction = { actions.sessionGoal(id, it) },
        )
    }
    val tagsAvailable = !starting && state.online && computer != null && state.link.desktop?.sessionTags == true
    var tagsOpen by remember(id, computer, tagsAvailable) { mutableStateOf(false) }
    if (tagsOpen && computer != null) {
        SessionTagsDialog(computer.first, id, actions::sessionTags, onDismiss = { tagsOpen = false })
    }
    val terminalAvailable = !starting && state.online && state.paired && state.link.desktop?.canOpenTerminal == true
    val diagnosticsAvailable = !starting && state.online && state.paired && state.link.desktop?.sessionDiagnostics == true
    var terminalOpen by remember(id, computer, terminalAvailable, state.link.onlineSince) { mutableStateOf(false) }
    var diagnosticsOpen by remember(id, computer, diagnosticsAvailable) { mutableStateOf(false) }
    if (terminalOpen) {
        val terminal = remember(id, computer, actions) { actions.terminal(id) }
        SessionTerminalDialog(terminal, state.session(id)?.projectCwd) { terminalOpen = false }
    }
    if (diagnosticsOpen) {
        SessionDiagnosticsDialog(
            id, actions, (actions as? SessionActivityActions)?.takeIf { state.link.desktop?.activity == true },
        ) { diagnosticsOpen = false }
    }
    val timelineAvailable = !starting && state.online && state.link.desktop?.sessionTimeline == true
    var timelineOpen by remember(id, computer, timelineAvailable) { mutableStateOf(false) }
    val exportAvailable = !starting && state.online && state.link.desktop?.sessionExport == true
    val htmlAvailable = state.link.desktop?.sessionExportHtml == true
    var exportOpen by remember(id, computer, exportAvailable, htmlAvailable) { mutableStateOf(false) }
    if (exportOpen) {
        ChatExportDialog(id, state.session(id)?.title, actions, onDismiss = { exportOpen = false }, htmlAvailable = htmlAvailable)
    }
    val versionsAvailable = state.link.desktop?.messageVersions == true
    var versionsOpen by remember(id, computer) { mutableStateOf(false) }
    if (versionsOpen) {
        MessageVersionsDialog(
            id,
            actions,
            deletionAvailable = state.online && state.link.desktop?.messageDeletion == true,
            onDismiss = { versionsOpen = false },
            onOpenSession = onOpenSession,
        )
    }
    var filesOpen by remember(id, computer) { mutableStateOf(false) }
    var reviewPlan by remember { mutableStateOf(false) }
    val pendingPlan = state.session(id)?.pendingPlanReview ?: transcript.sessionState.pendingPlanReview
    val canReview = pendingPlan && state.online && state.link.desktop?.activity == true && files != null && actions is SessionActivityActions
    LaunchedEffect(id, canReview, goalOpen, timelineOpen, tagsOpen, exportOpen, terminalOpen, diagnosticsOpen, scheduling) {
        if (canReview && !filesOpen && !goalOpen && !timelineOpen && !tagsOpen && !exportOpen && !terminalOpen && !diagnosticsOpen && scheduling == null) {
            reviewPlan = true
            filesOpen = true
        }
    }
    // A desktop file being previewed, as the link or listing named it.
    var previewing by rememberSaveable(id, computer) { mutableStateOf<String?>(null) }

    // A new session's history is fetched once its prompt is out; earlier, it would replace the prompt.
    LaunchedEffect(id, starting) { if (!starting) actions.open(id) }

    // Whether the chat keeps the newest line in view; off while the user reads further up.
    var following by remember(id, computer) { mutableStateOf(true) }
    var historyAnchor by remember(id) { mutableStateOf<Pair<String, Int>?>(null) }
    val showOlder = transcript.olderBefore != null && state.online
    val timestamp = transcript.items.firstOrNull()?.at
    var destination by remember(id, computer) { mutableStateOf<TimelineHit?>(null) }
    var highlighted by remember(id, computer) { mutableStateOf<TimelineHit?>(null) }
    if (timelineOpen) {
        SessionTimelineDialog(id, actions, onDismiss = { timelineOpen = false }) { hit ->
            following = false
            historyAnchor = null
            timelineOpen = false
            destination = hit
        }
    }
    // The mirror can finish paging before its latest state reaches this composition.
    val destinationIndex = destination?.let { hit -> blocks.indexOfFirst { it.containsHit(hit) } }
    LaunchedEffect(destination, destinationIndex) {
        val index = destinationIndex?.takeIf { it >= 0 } ?: return@LaunchedEffect
        val headers = (if (showOlder) 1 else 0) + (if (timestamp != null) 1 else 0)
        listState.scrollToItem(headers + index)
        highlighted = destination
        destination = null
    }
    LaunchedEffect(transcript.olderBefore, transcript.loadingOlder) {
        if (!transcript.loadingOlder) {
            val anchor = historyAnchor
            historyAnchor = null
            if (anchor != null && !following) {
                val index = blocks.indexOfFirst { it.id == anchor.first }
                val headers = (if (showOlder) 1 else 0) + (if (timestamp != null) 1 else 0)
                if (index >= 0) listState.scrollToItem(headers + index, -anchor.second)
            }
        }
    }
    val density = LocalDensity.current
    val slack = with(density) { FOLLOW_SLACK.toPx() }
    // Only the user's own scrolling decides: a drag stops following, and where it comes
    // to rest says whether to follow again. A follow's own animation never counts.
    LaunchedEffect(listState) {
        var dragged = false
        launch {
            listState.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) {
                    dragged = true
                    destination = null
                    highlighted = null
                    following = false
                }
            }
        }
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && dragged) {
                dragged = false
                historyAnchor = null
                following = listState.distanceToBottom() < slack
            }
        }
    }

    // Changes whenever new content streams in.
    val last = transcript.items.lastOrNull()
    val lastTurn = (last as? org.astravia.android.domain.remote.TranscriptItem.Assistant)?.turn
    val scrollKey = "${transcript.items.size}-${(lastTurn?.text?.length ?: 0) + (lastTurn?.thinking?.length ?: 0) + (lastTurn?.tools?.size ?: 0)}-${transcript.pendingQuestion?.requestId}"
    LaunchedEffect(scrollKey, following) { if (following) listState.followToBottom() }
    // Kept at the end while following: the chat opens there, and a reply that grows a
    // little on every frame as it plays out is glided along with.
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.totalItemsCount to listState.distanceToBottom() }.collect { (count, gap) ->
            if (!following || listState.isScrollInProgress || count == 0) return@collect
            when {
                gap == Float.MAX_VALUE -> listState.scrollToItem(count - 1, Int.MAX_VALUE)
                gap > 0f -> listState.scrollBy(gap)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            DrawerButton(onOpenHome)
            Box(Modifier.weight(1f)) {
                ModelMenu(
                    sessionId = id,
                    state = state,
                    busy = active || starting,
                    onChoose = { next -> actions.configure(id, next, transcript.sessionState) },
                )
            }
            headerActions()
            // The desktop's files (ADR-0139). The folder stays in the corner; an older desktop
            // explains itself when the panel opens. Pin, rename, and refresh live on the session list.
            if (schedulable != null || tagsAvailable || timelineAvailable || exportAvailable || terminalAvailable || diagnosticsAvailable || versionsAvailable || (files != null && actions is WorkViewModel)) {
                var moreMenuOpen by remember(id, computer) { mutableStateOf(false) }
                Box {
                    IconButton(
                        onClick = { moreMenuOpen = true },
                        enabled = !starting && state.online,
                        modifier = Modifier.testTag("chat.more"),
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(Res.string.chat_more))
                    }
                    DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                        if (schedulable != null) {
                            ScheduleChatItem(id) { moreMenuOpen = false; scheduling = schedulable }
                        }
                        if (tagsAvailable) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.session_tags_title)) },
                                modifier = Modifier.testTag("chat.tags"),
                                onClick = { moreMenuOpen = false; tagsOpen = true },
                            )
                        }
                        if (timelineAvailable) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.timeline_title)) },
                                modifier = Modifier.testTag("chat.timeline"),
                                onClick = { moreMenuOpen = false; timelineOpen = true },
                            )
                        }
                        if (terminalAvailable) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.terminal_title)) },
                                modifier = Modifier.testTag("chat.terminal"),
                                onClick = { moreMenuOpen = false; terminalOpen = true },
                            )
                        }
                        if (diagnosticsAvailable) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.diagnostics_title)) },
                                modifier = Modifier.testTag("chat.diagnostics"),
                                onClick = { moreMenuOpen = false; diagnosticsOpen = true },
                            )
                        }
                        if (exportAvailable) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (htmlAvailable) Res.string.chat_export_picker else Res.string.chat_export_title)) },
                                modifier = Modifier.testTag("chat.export"),
                                onClick = { moreMenuOpen = false; exportOpen = true },
                            )
                        }
                        if (versionsAvailable) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.versions_title)) },
                                modifier = Modifier.testTag("chat.versions"),
                                onClick = { moreMenuOpen = false; versionsOpen = true },
                            )
                        }
                        if (actions is WorkViewModel) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.session_retry)) },
                                enabled = !active,
                                onClick = {
                                    moreMenuOpen = false
                                    actions.retrySession(id)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.session_compact)) },
                                onClick = {
                                    moreMenuOpen = false
                                    actions.compactSession(id)
                                },
                            )
                        }
                    }
                }
            }
            if (files != null) {
                IconButton(
                    onClick = { reviewPlan = false; filesOpen = true },
                    enabled = !starting && state.online,
                    modifier = Modifier.testTag("chat.files"),
                ) {
                    Icon(Icons.Outlined.Folder, contentDescription = stringResource(Res.string.files_title))
                }
            }
        }
        // A link to a file on the desktop opens it here; web links go to the system as before.
        val systemLinks = LocalUriHandler.current
        val links =
            remember(systemLinks, files) {
                object : UriHandler {
                    override fun openUri(uri: String) {
                        when (val link = ReplyLink.classify(uri)) {
                            ReplyLink.System -> runCatching { systemLinks.openUri(uri) }
                            is ReplyLink.DesktopFile -> if (files != null) previewing = link.href
                        }
                    }
                }
            }
        Box(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalUriHandler provides links, LocalToolOutput provides outputLoader) {
                LazyColumn(
                    state = listState,
                    // The conversation fades out under the title and the composer instead of running into them.
                    modifier = Modifier.fillMaxSize().edgeFade(top = 12.dp, bottom = 16.dp).testTag("chat.list"),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    if (showOlder) {
                        item(key = "history.older") {
                            TextButton(
                                enabled = !transcript.loadingOlder,
                                onClick = {
                                    following = false
                                    // Compose's first visible row can be this button. Anchor a message instead.
                                    historyAnchor = listState.layoutInfo.visibleItemsInfo
                                        .firstOrNull { row -> blocks.any { it.id == row.key } }
                                        ?.let { row -> row.key.toString() to row.offset }
                                    actions.loadOlderHistory(id)
                                },
                                modifier = Modifier.fillMaxWidth().testTag("chat.older"),
                            ) {
                                Text(stringResource(if (transcript.loadingOlder) Res.string.chat_loading_history else Res.string.desktop_load_history))
                            }
                        }
                    }
                    timestamp?.let { at -> item(key = "timestamp") { MarkerRow(clockLabel(at)) } }
                    items(blocks, key = { it.id }) { block ->
                        when (block) {
                            is ChatBlock.User -> {
                                val focus = highlighted?.let { block.containsHit(it) } == true
                                val tint = MaterialTheme.colorScheme.primary.copy(alpha = .10f)
                                Box(Modifier.fillMaxWidth().then(if (focus) Modifier.background(tint) else Modifier)) {
                                    UserBubble(block.text, block.attachments, skillName = state::skillName)
                                }
                            }
                            is ChatBlock.Marker -> MarkerRow(block.text.ifEmpty { stringResource(Res.string.chat_compacted) })
                            is ChatBlock.Turn ->
                                AgentTurnView(
                                    block.turn,
                                    note = if (block.turn.streaming) activityLabel(transcript.sessionState.detail) else null,
                                    pluginViews = pluginViews,
                                    highlightedMessage = highlighted?.takeIf { block.containsHit(it) }?.id,
                                )
                        }
                    }
                    if (blocks.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                when {
                                    transcript.loaded -> workSessionTitle(state.session(id)?.title)
                                    // Unpaired and never kept on the phone: it will not load, so say so.
                                    state.unlinked != null -> stringResource(Res.string.unlinked_not_cached)
                                    else -> stringResource(Res.string.chat_loading_history)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.astraviaExtra.secondaryText,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }
            // Back to the newest line, once the user has scrolled away from it.
            ScrollToBottomButton(!following && blocks.isNotEmpty(), Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) {
                destination = null
                highlighted = null
                following = true
            }
        }
        if (canReview) {
            TextButton(
                onClick = { reviewPlan = true; filesOpen = true },
                modifier = Modifier.fillMaxWidth().testTag("chat.reviewPlan"),
            ) { Text(stringResource(Res.string.desktop_review_plan)) }
        }
        // While the agent waits on an answer, the question takes the composer's place.
        AnimatedContent(
            transcript.pendingQuestion,
            contentKey = { it?.requestId },
            transitionSpec = { (fadeIn(AstraviaMotion.snappy()) togetherWith fadeOut(AstraviaMotion.snappy())).using(SizeTransform(clip = false)) },
            label = "composer or question",
        ) { question ->
            if (state.unlinked != null) {
                // After an unpairing the chat stays readable; say why it cannot go on here.
                UnlinkedBar(onPair)
            } else if (question != null) {
                QuestionPanel(
                    request = question,
                    onSubmit = { answers -> actions.respond(id, question.requestId, answers) },
                    onCancel = { actions.respond(id, question.requestId, emptyList(), cancelled = true) },
                )
            } else {
                val imgPrefix = stringResource(Res.string.chat_quick_image_draft)
                val vidPrefix = stringResource(Res.string.chat_quick_video_draft)
                val pptPrefix = stringResource(Res.string.chat_quick_ppt_draft)
                val queue = transcript.sessionState.queue
                val canFollowUp = !starting && state.canFollowUp(id)
                Column(Modifier.fillMaxWidth()) {
                    if (canFollowUp || (queue?.visible == true && state.canManageQueue(id))) {
                        SessionQueueBar(
                            queue = queue,
                            updating = id in state.updatingQueues,
                            canFollowUp = canFollowUp,
                            canSend = draft.canSend,
                            onFollowUp = { actions.followUp(sessionId, draft) },
                            onAction = { action, itemId -> actions.changeQueue(id, action, itemId) },
                    editing = state.link.desktop?.queueEditing == true,
                    onSwap = { first, second -> actions.swapQueued(sessionId, first, second) },
                    onRecall = { actions.recallFollowUp(sessionId, it) },
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (goalsAvailable) GoalModeButton(transcript.goalSnapshot?.goal) { goalOpen = true }
                        listOf(
                            Triple(Icons.Filled.Image, stringResource(Res.string.chat_quick_image), imgPrefix),
                            Triple(Icons.Filled.Videocam, stringResource(Res.string.chat_quick_video), vidPrefix),
                            Triple(Icons.Filled.Slideshow, stringResource(Res.string.chat_quick_ppt), pptPrefix),
                        ).forEach { (icon, label, prefix) ->
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.workColors.card2,
                                modifier =
                                    Modifier.clickable {
                                        val nextText = if (draft.text.isBlank()) prefix else "$prefix${draft.text.trim()}"
                                        actions.setDraft(sessionId, draft.copy(text = nextText))
                                    },
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Text(label, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    Composer(
                        draft = draft,
                        onDraftChange = { actions.setDraft(sessionId, it) },
                        placeholder = stringResource(Res.string.chat_composer_placeholder),
                        onSend = {
                            following = true
                            actions.send(sessionId, it)
                        },
                        enabled = state.online && !starting,
                        busy = active,
                        onStop = { if (!starting) actions.stop(id) },
                        references = if (!starting && state.online && state.link.desktop?.fileReferences == true) {
                            ComposerReferences(ProjectReferenceScope.Session(id), actions::fileReferences)
                        } else null,
                        skills = state.session(id)?.projectCwd.let { cwd -> ComposerSkills(state.skillCatalog(cwd), { actions.loadSkills(cwd) }, state::skillName) },
                    )
                }
            }
        }
    }

    if (filesOpen && files != null) {
        val management = state.link.desktop?.fileManagement?.takeIf { state.online && !starting }
        val activity = state.link.desktop?.activity == true
        val gitDiff = state.link.desktop?.gitDiff == true
        if ((activity || gitDiff) && actions is SessionActivityActions) {
            SessionActivitySheet(
                fileSource = files,
                startOnPlan = reviewPlan,
                onOpenFile = { previewing = it },
                onLoadActivity = { actions.fetchSessionActivity(id) },
                onLoadTaskOutput = if (state.online && state.link.desktop?.taskOutput == true) {
                    { taskId -> actions.taskOutput(id, taskId) }
                } else null,
                onActivityAction = { act, taskId, mode -> actions.runSessionActivityAction(id, act, taskId, mode) },
                onRespondPlan = { reqId, decision, fb -> actions.respondToPlanReview(id, reqId, decision, fb) },
                onLoadGitStatus = { actions.fetchGitStatus(id) },
                gitDiff = state.online && gitDiff,
                activityEnabled = activity,
                fileRead = state.link.desktop?.fileRead == true,
                fileManagement = management,
                onDismiss = { filesOpen = false },
                active = active,
            )
        } else {
            FilesPanel(files, onOpenFile = { previewing = it }, onDismiss = { filesOpen = false }, active = active, management = management)
        }
    }
    previewing?.let { href ->
        if (files != null) key(id, computer, href) {
            FilePreviewScreen(
                files, href, onDismiss = { previewing = null }, active = active,
                canEdit = if (state.online) state.link.desktop?.fileWrite else null,
            )
        }
    }

    MirrorErrorDialog(state.lastError, actions::clearError)
}

/**
 * The chat's title: what the session is about, with the model and thinking level
 * underneath. Tapping it opens the model sheet, which switches either on the desktop;
 * not mid-turn, which would change the model under a running reply.
 */
@Composable
private fun ModelMenu(
    sessionId: String,
    state: MirrorState,
    busy: Boolean,
    onChoose: (ModelChoice) -> Unit,
) {
    val sessionState = state.transcript(sessionId).sessionState
    // Every session reads the desktop's one registry: New Session's copy stands in until
    // this chat's own list arrives, or when asking for it failed.
    val options = state.models[sessionId]?.takeIf { it.isNotEmpty() } ?: state.newSessionModels
    val current = options.firstOrNull { it.key == sessionState.modelKey }
    var picking by remember { mutableStateOf(false) }
    // A session New Session is still starting is titled by its prompt.
    val title =
        state.session(sessionId)?.title?.takeIf(String::isNotBlank)
            ?: (state.transcript(sessionId).items.firstOrNull() as? org.astravia.android.domain.remote.TranscriptItem.User)?.text
    ModelTitle(
        title = workSessionTitle(title),
        detail = listOfNotNull(
            worktreeLabel(state.session(sessionId)?.worktree),
            modelDetail(sessionState, current, state.desktop?.desktopName),
        ).joinToString(" · "),
        online = state.online,
        picks = options.isNotEmpty(),
        enabled = options.isNotEmpty() && !busy && state.online,
        onClick = { picking = true },
        modifier = Modifier.testTag("chat.modelMenu"),
    )
    if (picking) {
        ModelSheet(
            options = options,
            initial = ModelChoice(sessionState.modelKey, sessionState.thinkingLevel),
            onChange = onChoose,
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun modelDetail(state: RemoteSessionState, current: RemoteModelOption?, desktopName: String?): String {
    val name = current?.name ?: state.model ?: desktopName.orEmpty()
    val level = ModelChoice.shownLevel(state.thinkingLevel, current)
    return if (level != null) "$name · ${levelLabel(level)}" else name
}

/** The alert for a failed desktop action, worded in the phone's language. */
@Composable
fun MirrorErrorDialog(error: MirrorError?, onDismiss: () -> Unit) {
    if (error == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(error.message()) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.confirm)) } },
    )
}

@Composable
private fun ScrollToBottomButton(visible: Boolean, modifier: Modifier, onClick: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(AstraviaMotion.snappy()) + scaleIn(AstraviaMotion.bouncy(), 0.6f),
        exit = fadeOut(AstraviaMotion.snappy()) + scaleOut(AstraviaMotion.snappy(), 0.6f),
        modifier = modifier,
    ) {
        GlassCircleButton(Icons.Filled.KeyboardArrowDown, stringResource(Res.string.chat_scroll_to_bottom), onClick = onClick, size = 40.dp, tag = "chat.toBottom")
    }
}

/** How close to the end counts as being at it, so a reply resumes following. */
private val FOLLOW_SLACK = 80.dp

/** Pixels between what is shown and the end of the list; 0 at the bottom, MAX_VALUE while the last item is off screen. */
private fun LazyListState.distanceToBottom(): Float {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return 0f
    if (last.index < info.totalItemsCount - 1) return Float.MAX_VALUE
    return (last.offset + last.size - (info.viewportEndOffset - info.afterContentPadding)).coerceAtLeast(0).toFloat()
}

/** Glides to the newest line: to the last item first if it is off screen, then to its end. */
private suspend fun LazyListState.followToBottom() {
    val count = layoutInfo.totalItemsCount
    if (count == 0) return
    if ((layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) < count - 1) scrollToItem(count - 1)
    val gap = distanceToBottom()
    if (gap > 0f && gap < Float.MAX_VALUE) animateScrollBy(gap, AstraviaMotion.smooth())
}

@Composable
private fun UnlinkedBar(onPair: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("chat.unlinked"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(Res.string.unlinked_readonly),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.astraviaExtra.secondaryText,
            modifier = Modifier.weight(1f),
        )
        GlassCapsuleButton(text = stringResource(Res.string.work_unpaired_scan), onClick = onPair, height = 40.dp, tag = "chat.unlinked.pair")
    }
}
