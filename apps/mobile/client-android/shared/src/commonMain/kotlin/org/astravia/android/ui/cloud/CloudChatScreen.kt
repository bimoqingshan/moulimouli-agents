package org.astravia.android.ui.cloud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudAgentMode
import org.astravia.android.domain.cloud.CloudAssetCacheKey
import org.astravia.android.domain.cloud.CloudAttachment
import org.astravia.android.domain.cloud.CloudDraftResult
import org.astravia.android.domain.cloud.requiresCloudUpload
import org.astravia.android.domain.cloud.MAX_CLOUD_ATTACHMENTS
import org.astravia.android.domain.cloud.CloudMarketSkill
import org.astravia.android.domain.cloud.CloudMediaOptions
import org.astravia.android.domain.cloud.CloudMessage
import org.astravia.android.domain.cloud.CloudModelOption
import org.astravia.android.domain.cloud.CloudReasoningEffort
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.CloudTurnFailure
import org.astravia.android.domain.cloud.CloudToolCallRecord
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.resources.Res
import org.astravia.android.resources.chat_attach_too_many
import org.astravia.android.resources.chat_camera_denied
import org.astravia.android.resources.chat_camera_unavailable
import org.astravia.android.resources.cloud_chat_file_invalid
import org.astravia.android.resources.cloud_chat_preparing
import org.astravia.android.resources.cloud_chat_fork_failed
import org.astravia.android.resources.cloud_chat_stop_failed
import org.astravia.android.resources.cloud_chat_upload_original
import org.astravia.android.resources.cloud_document_no_text
import org.astravia.android.resources.cloud_document_unreadable
import org.astravia.android.resources.cloud_document_too_large
import org.astravia.android.resources.cloud_document_unsupported
import org.astravia.android.resources.cloud_document_unavailable
import org.astravia.android.resources.cloud_document_busy
import org.astravia.android.resources.cloud_document_preview
import org.astravia.android.resources.cloud_document_partial
import org.astravia.android.resources.cloud_document_read
import org.astravia.android.resources.cloud_chat_upload_budget
import org.astravia.android.resources.cloud_chat_upload_failed
import org.jetbrains.compose.resources.pluralStringResource
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.feedback_submit
import org.astravia.android.resources.report_action
import org.astravia.android.resources.report_detail_hint
import org.astravia.android.resources.report_reason_copyright
import org.astravia.android.resources.report_reason_illegal
import org.astravia.android.resources.report_reason_inappropriate
import org.astravia.android.resources.report_reason_misinformation
import org.astravia.android.resources.report_reason_other
import org.astravia.android.resources.report_submitted
import org.astravia.android.resources.report_title
import org.astravia.android.resources.cloud_agent_effort_auto
import org.astravia.android.resources.cloud_agent_effort_high
import org.astravia.android.resources.cloud_agent_effort_low
import org.astravia.android.resources.cloud_agent_effort_medium
import org.astravia.android.resources.cloud_agent_preset_coding
import org.astravia.android.resources.cloud_agent_preset_coding_prompt
import org.astravia.android.resources.cloud_agent_preset_general
import org.astravia.android.resources.cloud_agent_preset_general_prompt
import org.astravia.android.resources.cloud_agent_preset_translate
import org.astravia.android.resources.cloud_agent_preset_translate_prompt
import org.astravia.android.resources.cloud_agent_preset_writing
import org.astravia.android.resources.cloud_agent_preset_writing_prompt
import org.astravia.android.resources.cloud_agent_reasoning_header
import org.astravia.android.resources.cloud_chat_artifact_chart
import org.astravia.android.resources.cloud_chat_artifact_export
import org.astravia.android.resources.cloud_chat_artifact_html
import org.astravia.android.resources.cloud_chat_artifact_preview
import org.astravia.android.resources.cloud_chat_artifact_slides
import org.astravia.android.resources.cloud_chat_artifact_svg
import org.astravia.android.resources.cloud_chat_doc_docx
import org.astravia.android.resources.cloud_chat_doc_download_share
import org.astravia.android.resources.cloud_chat_doc_open_with
import org.astravia.android.resources.cloud_chat_doc_pages
import org.astravia.android.resources.cloud_chat_doc_pdf
import org.astravia.android.resources.cloud_chat_doc_pptx
import org.astravia.android.resources.cloud_chat_doc_preview
import org.astravia.android.resources.cloud_chat_doc_xlsx
import org.astravia.android.resources.cloud_chat_tool_create_docx
import org.astravia.android.resources.cloud_chat_tool_create_pdf
import org.astravia.android.resources.cloud_chat_tool_create_pptx
import org.astravia.android.resources.cloud_chat_tool_create_xlsx
import org.astravia.android.resources.cloud_chat_attach
import org.astravia.android.resources.cloud_chat_model_group_image
import org.astravia.android.resources.cloud_chat_model_group_text
import org.astravia.android.resources.cloud_chat_model_group_video
import org.astravia.android.resources.cloud_chat_tool_failed
import org.astravia.android.resources.cloud_chat_tool_image_edit
import org.astravia.android.resources.cloud_chat_tool_image_gen
import org.astravia.android.resources.cloud_chat_tool_render_artifact
import org.astravia.android.resources.cloud_chat_tool_video_gen
import org.astravia.android.resources.cloud_chat_tool_web_fetch
import org.astravia.android.resources.cloud_chat_tool_web_search
import org.astravia.android.resources.cloud_chat_video_failed
import org.astravia.android.resources.cloud_chat_video_generating
import org.astravia.android.resources.cloud_chat_video_play
import org.astravia.android.resources.cloud_chat_video_ready
import org.astravia.android.resources.cloud_chat_video_tag
import org.astravia.android.resources.cloud_chat_edit_resend
import org.astravia.android.resources.cloud_chat_edit_title
import org.astravia.android.resources.cloud_chat_export_markdown
import org.astravia.android.resources.cloud_chat_exported
import org.astravia.android.resources.cloud_chat_generating_image
import org.astravia.android.resources.cloud_chat_greeting
import org.astravia.android.resources.cloud_chat_image_generated
import org.astravia.android.resources.cloud_chat_image_retry
import org.astravia.android.resources.cloud_chat_image_tag
import org.astravia.android.resources.cloud_chat_market_skills
import org.astravia.android.resources.cloud_chat_no_models
import org.astravia.android.resources.cloud_chat_placeholder
import org.astravia.android.resources.cloud_chat_prompt_1
import org.astravia.android.resources.cloud_chat_prompt_2
import org.astravia.android.resources.cloud_chat_prompt_3
import org.astravia.android.resources.cloud_chat_quota_cta
import org.astravia.android.resources.cloud_chat_regenerate
import org.astravia.android.resources.cloud_chat_remove_attachment
import org.astravia.android.resources.cloud_chat_scroll_bottom
import org.astravia.android.resources.cloud_chat_select_model
import org.astravia.android.resources.cloud_chat_send
import org.astravia.android.resources.cloud_chat_settings_title
import org.astravia.android.resources.cloud_chat_stop
import org.astravia.android.resources.cloud_chat_streaming
import org.astravia.android.resources.cloud_chat_subtitle
import org.astravia.android.resources.cloud_chat_switch_computer
import org.astravia.android.resources.cloud_chat_system_prompt_label
import org.astravia.android.resources.cloud_chat_thinking
import org.astravia.android.resources.cloud_chat_title_label
import org.astravia.android.resources.cloud_chat_voice
import org.astravia.android.resources.cloud_chat_voice_failed
import org.astravia.android.resources.cloud_chat_voice_stop
import org.astravia.android.resources.cloud_new_chat
import org.astravia.android.resources.copy
import org.astravia.android.resources.save
import org.astravia.android.ui.chat.MarkdownContent
import org.astravia.android.ui.design.AstraviaSheet
import org.astravia.android.ui.design.GlassCapsuleButton
import org.astravia.android.ui.design.GlassSurface
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.design.springClickable
import org.astravia.android.ui.media.imageBitmapFromBytes
import org.astravia.android.ui.shell.DrawerButton
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.AttachmentPick
import org.astravia.android.ui.work.AttachmentSheet
import org.astravia.android.resources.chat_read_aloud
import org.astravia.android.resources.chat_read_stop
import org.astravia.android.ui.design.MouliDynamicLogo
import org.astravia.android.ui.design.withUniqueKeys
import org.astravia.android.ui.theme.LocalChatFontScale
import org.astravia.android.ui.work.rememberReadAloud
import org.astravia.android.ui.work.HtmlPreview
import org.astravia.android.ui.work.MediaPreview
import org.astravia.android.ui.work.rememberAttachmentLaunchers
import org.astravia.android.ui.work.rememberDictation
import org.astravia.android.ui.work.rememberFileExport
import org.astravia.android.ui.work.workColors

private const val MAX_CACHED_IMAGE_BITMAPS = 16

private object CloudBitmapMemoryCache {
    private val lock = Any()
    private val lru = LinkedHashMap<String, ImageBitmap>(16, 0.75f, true)

    fun get(key: String): ImageBitmap? {
        if (key.isBlank()) return null
        return synchronized(lock) { lru[key] }
    }

    fun put(key: String, bitmap: ImageBitmap) {
        if (key.isBlank()) return
        synchronized(lock) {
            lru[key] = bitmap
            val iter = lru.entries.iterator()
            while (lru.size > MAX_CACHED_IMAGE_BITMAPS && iter.hasNext()) {
                iter.next()
                iter.remove()
            }
        }
    }
}

@Composable
fun CloudChatScreen(
    state: CloudState,
    onOpenHome: () -> Unit,
    onNewChat: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSetDefaultImageModel: (String) -> Unit = {},
    onSetDefaultVideoModel: (String) -> Unit = {},
    onSend: (String, List<CloudAttachment>) -> Boolean,
    onStop: () -> Unit,
    onRegenerate: (String) -> Unit = {},
    onEditAndResend: (String, String) -> Unit = { _, _ -> },
    onReasoningEffort: (CloudReasoningEffort) -> Unit = {},
    onRenameConversation: (String, String) -> Unit = { _, _ -> },
    onUpdateConversationSystemPrompt: (String, String) -> Unit = { _, _ -> },
    onExportMarkdown: () -> String = { "" },
    onDraftTextChange: (String) -> Unit = {},
    onAgentModeChange: (CloudAgentMode) -> Unit = {},
    onMediaOptionsChange: (CloudMediaOptions) -> Unit = {},
    onWebSearchChange: (Boolean) -> Unit = {},
    onLoadAssetBytes: suspend (String) -> ByteArray = { ByteArray(0) },
    onOpenAccount: () -> Unit = {},
    onAddAttachments: (List<PromptAttachment>) -> Int,
    onRemoveAttachment: (String) -> Unit,
    onSendDraft: suspend () -> CloudDraftResult,
    onSwitchToComputer: () -> Unit,
    onClearError: () -> Unit,
    voiceRate: Float = 1.0f,
    voiceAutoRead: Boolean = false,
    onReportMessage: suspend (CloudMessage, String, String) -> Unit = { _, _, _ -> },
    onWorkspaceFiles: ((String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val fileExport = rememberFileExport()
    val readAloud = rememberReadAloud()
    val input = state.draftText
    val attachments = state.draftAttachments
    var modelSheetOpen by remember { mutableStateOf(false) }
    var attachSheetOpen by remember { mutableStateOf(false) }
    var settingsSheetOpen by remember { mutableStateOf(false) }
    var editingMessage by remember { mutableStateOf<CloudMessage?>(null) }
    var reportingMessage by remember { mutableStateOf<CloudMessage?>(null) }
    var previewImage by remember { mutableStateOf<ImageBitmap?>(null) }
    var previewVideo by remember { mutableStateOf<CloudAttachment?>(null) }
    var previewArtifact by remember { mutableStateOf<CloudAttachment?>(null) }
    var transientNotice by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val dictation = rememberDictation()
    val voiceFailedText = stringResource(Res.string.cloud_chat_voice_failed)
    val exportedText = stringResource(Res.string.cloud_chat_exported)
    val reportSubmittedText = stringResource(Res.string.report_submitted)

    val isNearBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total == 0 || lastVisible >= total - 2
        }
    }

    var draftError by remember { mutableStateOf<String?>(null) }
    val noModelText = stringResource(Res.string.cloud_chat_no_models)
    val uploadBudget = stringResource(Res.string.cloud_chat_upload_budget)
    val uploadFailed = stringResource(Res.string.cloud_chat_upload_failed)
    val invalidFile = stringResource(Res.string.cloud_chat_file_invalid)
    val tooMany = pluralStringResource(Res.plurals.chat_attach_too_many, MAX_CLOUD_ATTACHMENTS, MAX_CLOUD_ATTACHMENTS)
    val denied = stringResource(Res.string.chat_camera_denied)
    val noCamera = stringResource(Res.string.chat_camera_unavailable)
    val launchers = rememberAttachmentLaunchers { pick ->
        when (pick) {
            is AttachmentPick.Picked -> if (onAddAttachments(pick.attachments) > 0) draftError = tooMany
            is AttachmentPick.TooLarge, AttachmentPick.ReadFailed -> draftError = invalidFile
            AttachmentPick.TooMany -> draftError = tooMany
            AttachmentPick.CameraDenied -> draftError = denied
            AttachmentPick.CameraUnavailable -> draftError = noCamera
        }
    }

    val lastMsgContent = state.messages.lastOrNull()?.content.orEmpty()
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }
    LaunchedEffect(lastMsgContent.length) {
        if (state.messages.isNotEmpty() && isNearBottom && !listState.isScrollInProgress) {
            listState.scrollToItem(state.messages.lastIndex)
        }
    }

    val activeConversation = state.activeChat

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.astraviaExtra.pageBackground)
            .statusBarsPadding()
            .imePadding(),
    ) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DrawerButton(onClick = onOpenHome)
            GlassSurface(
                Modifier
                    .weight(1f, fill = false)
                    .springClickable { modelSheetOpen = true }
                    .testTag("cloud.modelPicker"),
                shape = CircleShape,
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        state.activeModel?.displayName ?: stringResource(Res.string.cloud_chat_select_model),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 148.dp),
                    )
                    Icon(Icons.Filled.UnfoldMore, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = { settingsSheetOpen = true },
                modifier = Modifier.testTag("cloud.chatSettings"),
            ) {
                Icon(
                    Icons.Outlined.Tune,
                    contentDescription = stringResource(Res.string.cloud_chat_settings_title),
                )
            }
            IconButton(
                onClick = onSwitchToComputer,
                modifier = Modifier.testTag("cloud.switchComputer"),
            ) {
                Icon(
                    Icons.Outlined.DesktopWindows,
                    contentDescription = stringResource(Res.string.cloud_chat_switch_computer),
                )
            }
            IconButton(
                onClick = onNewChat,
                modifier = Modifier.testTag("cloud.newChat"),
            ) {
                Icon(
                    Icons.Outlined.EditNote,
                    contentDescription = stringResource(Res.string.cloud_new_chat),
                )
            }
        }

        CloudChatHeading(state, onWorkspaceFiles)

        // Body
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loadingMessages -> {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                state.messages.isEmpty() -> {
                    CloudWelcomeEmpty(
                        onPickPrompt = { prompt ->
                            onClearError()
                            if (!state.preparingDraft && !onSend(prompt, emptyList())) draftError = noModelText
                        },
                    )
                }
                else -> {
                    val keyedMessages = state.messages.withUniqueKeys { it.id }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(keyedMessages, key = { it.first }) { (_, msg) ->
                            CloudMessageItem(
                                message = msg,
                                autoExpandThinking = state.autoExpandThinking,
                                isImageModel = state.activeModel?.category == "image" || state.agentMode == CloudAgentMode.Image,
                                onLoadAssetBytes = onLoadAssetBytes,
                                onPreviewImage = { previewImage = it },
                                onPreviewVideo = { previewVideo = it },
                                onPreviewArtifact = { previewArtifact = it },
                                onEdit = { editingMessage = msg },
                                onRegenerate = { onRegenerate(msg.id) },
                                onReport = { reportingMessage = msg },
                                isReadingAloud = readAloud.speakingId == msg.id,
                                onToggleReadAloud = {
                                    if (readAloud.speakingId == msg.id) {
                                        readAloud.stop()
                                    } else {
                                        readAloud.speak(msg.id, msg.content, voiceRate)
                                    }
                                },
                            )
                        }
                    }
                    if (!isNearBottom) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.workColors.card2,
                            shadowElevation = 2.dp,
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(14.dp)
                                    .clickable {
                                        scope.launch {
                                            if (state.messages.isNotEmpty()) {
                                                listState.animateScrollToItem(state.messages.lastIndex)
                                            }
                                        }
                                    },
                        ) {
                            Icon(
                                Icons.Filled.ArrowDownward,
                                contentDescription = stringResource(Res.string.cloud_chat_scroll_bottom),
                                modifier = Modifier.padding(10.dp).size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        transientNotice?.takeIf { it.isNotBlank() }?.let { note ->
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.workColors.green,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }

        if (state.preparingDraft || draftError != null) {
            Text(
                if (state.preparingDraft) stringResource(Res.string.cloud_chat_preparing) else draftError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (state.preparingDraft) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        val lastMessageError = state.messages.lastOrNull()?.error
        val err = when (state.turnFailure) {
            CloudTurnFailure.Fork -> stringResource(Res.string.cloud_chat_fork_failed)
            CloudTurnFailure.Stop -> stringResource(Res.string.cloud_chat_stop_failed)
            null -> state.error?.takeIf { state.lastErrorIsQuota || it != lastMessageError }
        }
        if (!err.isNullOrBlank()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.workColors.red,
                    modifier = Modifier.weight(1f),
                )
                if (state.lastErrorIsQuota) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.workColors.pill,
                        modifier = Modifier.clickable(onClick = onOpenAccount),
                    ) {
                        Text(
                            stringResource(Res.string.cloud_chat_quota_cta),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.workColors.pillInk,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }

        // Reasoning effort pill (for reasoning-capable models)
        if (state.activeModel?.reasoning == true) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val efforts = CloudReasoningEffort.entries
                val currentIdx = efforts.indexOf(state.reasoningEffort).coerceAtLeast(0)
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.workColors.card2,
                    modifier =
                        Modifier.clickable {
                            onReasoningEffort(efforts[(currentIdx + 1) % efforts.size])
                        },
                ) {
                    Text(
                        "${stringResource(Res.string.cloud_agent_reasoning_header)}: ${effortLabel(state.reasoningEffort)}",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Attachment chip strip
        if (attachments.isNotEmpty()) {
            if (remember(attachments) { attachments.any { it.id !in state.workspaceAttachments && it.requiresCloudUpload } }) {
                Text(
                    stringResource(Res.string.cloud_chat_upload_original),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                attachments.forEach { att ->
                    val thumb = remember(att.id) {
                        if (att.kind == AttachmentKind.Image) imageBitmapFromBytes(att.data) else null
                    }
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.workColors.card2) {
                        Row(
                            Modifier.padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb,
                                    contentDescription = att.name,
                                    contentScale = ContentScale.Crop,
                                    modifier =
                                        Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { previewImage = thumb },
                                )
                            } else {
                                Icon(
                                    if (att.kind == AttachmentKind.Image) Icons.Filled.Image else Icons.Filled.Description,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            Text(
                                att.name,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 110.dp),
                            )
                            IconButton(
                                onClick = {
                                    draftError = null
                                    onRemoveAttachment(att.id)
                                },
                                modifier = Modifier.size(22.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(Res.string.cloud_chat_remove_attachment),
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Composer
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.workColors.card2,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    enabled = !state.preparingDraft && attachments.size < MAX_CLOUD_ATTACHMENTS,
                    onClick = {
                        draftError = null
                        attachSheetOpen = true
                    },
                    modifier = Modifier.size(36.dp).testTag("cloud.attach"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.cloud_chat_attach))
                }
                Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    if (input.isEmpty() && !dictation.listening) {
                        Text(
                            stringResource(Res.string.cloud_chat_placeholder),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = if (dictation.listening && dictation.transcript.isNotBlank()) dictation.transcript else input,
                        onValueChange = {
                            if (!dictation.listening) {
                                onDraftTextChange(it)
                            }
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth().testTag("cloud.composer"),
                    )
                }
                IconButton(
                    onClick = {
                        scope.launch {
                            if (dictation.listening) {
                                val heard = dictation.stop().trim()
                                if (heard.isNotEmpty()) {
                                    onDraftTextChange(if (input.isBlank()) heard else "$input $heard")
                                }
                            } else {
                                transientNotice = null
                                val failure = dictation.start()
                                if (failure != null) {
                                    transientNotice = voiceFailedText
                                }
                            }
                        }
                    },
                    modifier = Modifier.size(36.dp).testTag("cloud.voice"),
                ) {
                    Icon(
                        if (dictation.listening) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = stringResource(if (dictation.listening) Res.string.cloud_chat_voice_stop else Res.string.cloud_chat_voice),
                        tint = if (dictation.listening) MaterialTheme.workColors.red else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.streaming) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.workColors.pill)
                            .clickable(onClick = onStop)
                            .testTag("cloud.stop"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Stop,
                            contentDescription = stringResource(Res.string.cloud_chat_stop),
                            tint = MaterialTheme.workColors.pillInk,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    val canSend = !state.loadingMessages && !state.preparingDraft && !state.workspaceSaving && (input.isNotBlank() || attachments.isNotEmpty())
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (canSend) MaterialTheme.workColors.pill else MaterialTheme.colorScheme.outlineVariant)
                            .clickable(enabled = canSend) {
                                transientNotice = null
                                draftError = null
                                scope.launch {
                                    when (onSendDraft()) {
                                        CloudDraftResult.NoModel -> draftError = noModelText
                                        CloudDraftResult.UploadFailed -> draftError = uploadFailed
                                        CloudDraftResult.TooLarge -> draftError = uploadBudget
                                        CloudDraftResult.Accepted, CloudDraftResult.Cancelled -> Unit
                                    }
                                }
                            }
                            .testTag("cloud.send"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.ArrowUpward,
                            contentDescription = stringResource(Res.string.cloud_chat_send),
                            tint = if (canSend) MaterialTheme.workColors.pillInk else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }

    if (modelSheetOpen) {
        CloudCategorizedModelPickerSheet(
            models = state.models,
            selectedTextModelId = state.activeModel?.modelId.orEmpty(),
            defaultTextModelId = state.activeDefaultTextModel?.modelId.orEmpty(),
            defaultImageModelId = state.activeDefaultImageModel?.modelId.orEmpty(),
            defaultVideoModelId = state.activeDefaultVideoModel?.modelId.orEmpty(),
            onSelectCategoryModel = { category, modelId ->
                when (category) {
                    "image" -> onSetDefaultImageModel(modelId)
                    "video" -> onSetDefaultVideoModel(modelId)
                    else -> onSelectModel(modelId)
                }
                modelSheetOpen = false
            },
            onDismiss = { modelSheetOpen = false },
        )
    }

    if (attachSheetOpen) {
        AttachmentSheet(launchers = launchers, onDismiss = { attachSheetOpen = false })
    }

    if (settingsSheetOpen) {
        CloudConversationSettingsSheet(
            title = activeConversation?.title.orEmpty(),
            systemPrompt = activeConversation?.systemPrompt?.ifBlank { state.defaultSystemPrompt } ?: state.defaultSystemPrompt,
            reasoningEffort = state.reasoningEffort,
            marketSkills = state.marketSkills,
            canRename = activeConversation != null,
            canExport = state.messages.isNotEmpty(),
            onReasoningEffort = onReasoningEffort,
            onSave = { nextTitle, nextPrompt ->
                val id = activeConversation?.id
                if (id != null) {
                    if (nextTitle.isNotBlank() && nextTitle != activeConversation.title) {
                        onRenameConversation(id, nextTitle)
                    }
                    onUpdateConversationSystemPrompt(id, nextPrompt)
                }
                settingsSheetOpen = false
            },
            onExport = {
                val md = onExportMarkdown()
                if (md.isNotBlank()) {
                    clipboard.setText(AnnotatedString(md))
                    transientNotice = exportedText
                }
                settingsSheetOpen = false
            },
            onDismiss = { settingsSheetOpen = false },
        )
    }

    previewImage?.let { img ->
        Dialog(
            onDismissRequest = { previewImage = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f)).clickable { previewImage = null }) {
                Image(
                    bitmap = img,
                    contentDescription = stringResource(Res.string.cloud_chat_image_generated),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                )
                IconButton(
                    onClick = { previewImage = null },
                    modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close), tint = Color.White)
                }
            }
        }
    }

    previewVideo?.let { video ->
        var videoBytes by remember(video.assetUrl, video.taskId) { mutableStateOf<ByteArray?>(null) }
        var loadFailed by remember(video.assetUrl, video.taskId) { mutableStateOf(false) }
        LaunchedEffect(video.assetUrl) {
            if (video.assetUrl.isNotBlank()) {
                val res = runCatching { onLoadAssetBytes(video.assetUrl) }
                videoBytes = res.getOrNull()
                loadFailed = res.isFailure || videoBytes == null
            } else {
                loadFailed = true
            }
        }
        Dialog(
            onDismissRequest = { previewVideo = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        video.title.ifBlank { video.name },
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    videoBytes?.let { data ->
                        IconButton(onClick = { scope.launch { fileExport.share(video.name, video.mimeType.ifBlank { "video/mp4" }, data) } }) {
                            Icon(Icons.Filled.Share, contentDescription = null, tint = Color.White)
                        }
                    }
                    IconButton(onClick = { previewVideo = null }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close), tint = Color.White)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val bytes = videoBytes
                    when {
                        loadFailed -> Text(stringResource(Res.string.cloud_chat_video_failed), color = Color.White)
                        bytes == null -> CircularProgressIndicator(color = Color.White)
                        else -> MediaPreview(name = video.name, data = bytes, audio = false, modifier = Modifier.fillMaxSize(), onUnplayable = { loadFailed = true })
                    }
                }
            }
        }
    }

    previewArtifact?.let { artifact ->
        val isOfficeOrPdf = artifact.kind in setOf("pptx", "docx", "xlsx", "pdf")
        var html by remember(artifact.previewUrl, artifact.assetUrl, artifact.textContent) { mutableStateOf(artifact.textContent) }
        var downloading by remember(artifact.assetUrl) { mutableStateOf(false) }
        LaunchedEffect(artifact.previewUrl, artifact.assetUrl, artifact.textContent) {
            val targetUrl = artifact.previewUrl.ifBlank { if (!isOfficeOrPdf) artifact.assetUrl else "" }
            if (html.isBlank() && targetUrl.isNotBlank()) {
                html = runCatching { onLoadAssetBytes(targetUrl).decodeToString() }.getOrDefault("")
            }
        }
        Dialog(
            onDismissRequest = { previewArtifact = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground).statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        artifact.title.ifBlank { artifact.name },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    if (isOfficeOrPdf && artifact.assetUrl.isNotBlank()) {
                        IconButton(
                            enabled = !downloading,
                            onClick = {
                                scope.launch {
                                    downloading = true
                                    runCatching {
                                        val data = onLoadAssetBytes(artifact.assetUrl)
                                        fileExport.open(artifact.name, artifact.mimeType, data)
                                    }
                                    downloading = false
                                }
                            },
                        ) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = stringResource(Res.string.cloud_chat_doc_open_with))
                        }
                        IconButton(
                            enabled = !downloading,
                            onClick = {
                                scope.launch {
                                    downloading = true
                                    runCatching {
                                        val data = onLoadAssetBytes(artifact.assetUrl)
                                        fileExport.share(artifact.name, artifact.mimeType, data)
                                    }
                                    downloading = false
                                }
                            },
                        ) {
                            if (downloading) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Share, contentDescription = stringResource(Res.string.cloud_chat_doc_download_share))
                            }
                        }
                    } else if (html.isNotBlank()) {
                        IconButton(onClick = { scope.launch { fileExport.share(artifact.name.ifBlank { "artifact.html" }, "text/html", html.encodeToByteArray()) } }) {
                            Icon(Icons.Filled.Share, contentDescription = stringResource(Res.string.cloud_chat_artifact_export))
                        }
                    }
                    IconButton(onClick = { previewArtifact = null }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                    }
                }
                if (html.isBlank()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    HtmlPreview(html = html, modifier = Modifier.weight(1f).fillMaxWidth(), zoomable = true, scripts = true)
                }
            }
        }
    }

    reportingMessage?.let { targetMsg ->
        var selectedReason by remember(targetMsg.id) { mutableStateOf("inappropriate") }
        var detail by remember(targetMsg.id) { mutableStateOf("") }
        var busy by remember(targetMsg.id) { mutableStateOf(false) }
        val reasons =
            listOf(
                "inappropriate" to stringResource(Res.string.report_reason_inappropriate),
                "illegal" to stringResource(Res.string.report_reason_illegal),
                "misinformation" to stringResource(Res.string.report_reason_misinformation),
                "copyright" to stringResource(Res.string.report_reason_copyright),
                "other" to stringResource(Res.string.report_reason_other),
            )
        AlertDialog(
            onDismissRequest = { if (!busy) reportingMessage = null },
            title = { Text(stringResource(Res.string.report_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    reasons.forEach { (key, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { selectedReason = key }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selectedReason == key, onClick = { selectedReason = key })
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    OutlinedTextField(
                        value = detail,
                        onValueChange = { detail = it },
                        label = { Text(stringResource(Res.string.report_detail_hint)) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                onReportMessage(targetMsg, selectedReason, detail.trim())
                                transientNotice = reportSubmittedText
                            } catch (e: Throwable) {
                                transientNotice = e.message
                            } finally {
                                busy = false
                                reportingMessage = null
                            }
                        }
                    },
                ) { Text(stringResource(Res.string.feedback_submit)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { reportingMessage = null }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    editingMessage?.let { target ->
        var draft by remember(target.id) { mutableStateOf(target.content) }
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            title = { Text(stringResource(Res.string.cloud_chat_edit_title)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    minLines = 2,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = draft.isNotBlank(),
                    onClick = {
                        editingMessage = null
                        onEditAndResend(target.id, draft.trim())
                    },
                ) { Text(stringResource(Res.string.cloud_chat_send)) }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}

@Composable
private fun effortLabel(effort: CloudReasoningEffort): String =
    when (effort) {
        CloudReasoningEffort.Auto -> stringResource(Res.string.cloud_agent_effort_auto)
        CloudReasoningEffort.Low -> stringResource(Res.string.cloud_agent_effort_low)
        CloudReasoningEffort.Medium -> stringResource(Res.string.cloud_agent_effort_medium)
        CloudReasoningEffort.High -> stringResource(Res.string.cloud_agent_effort_high)
    }

@OptIn(ExperimentalEncodingApi::class)
private fun decodeDataUrlBitmap(dataUrl: String): ImageBitmap? {
    if (!dataUrl.startsWith("data:image/")) return null
    val idx = dataUrl.indexOf(',')
    if (idx <= 0 || idx + 1 >= dataUrl.length) return null
    return runCatching {
        val bytes = Base64.decode(dataUrl.substring(idx + 1))
        imageBitmapFromBytes(bytes)
    }.getOrNull()
}

@Composable
private fun CloudWelcomeEmpty(onPickPrompt: (String) -> Unit) {
    val prompts =
        listOf(
            stringResource(Res.string.cloud_chat_prompt_1),
            stringResource(Res.string.cloud_chat_prompt_2),
            stringResource(Res.string.cloud_chat_prompt_3),
        )
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MouliDynamicLogo(iconHeight = 54.dp, wordmarkSize = 32.sp)
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(Res.string.cloud_chat_greeting),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(Res.string.cloud_chat_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            prompts.forEach { prompt ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.workColors.card2,
                    modifier = Modifier.fillMaxWidth().clickable { onPickPrompt(prompt) },
                ) {
                    Text(
                        prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudMessageItem(
    message: CloudMessage,
    autoExpandThinking: Boolean,
    isImageModel: Boolean,
    onLoadAssetBytes: suspend (String) -> ByteArray,
    onPreviewImage: (ImageBitmap) -> Unit,
    onPreviewVideo: (CloudAttachment) -> Unit,
    onPreviewArtifact: (CloudAttachment) -> Unit,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit,
    onReport: () -> Unit = {},
    isReadingAloud: Boolean = false,
    onToggleReadAloud: () -> Unit = {},
) {
    val isUser = message.role == "user"
    val clipboard = LocalClipboardManager.current
    val chatScale = LocalChatFontScale.current
    var showReasoning by remember(message.id, autoExpandThinking) { mutableStateOf(autoExpandThinking) }

    if (isUser) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (message.attachments.isNotEmpty()) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    message.attachments.forEach { att ->
                        val bitmap = remember(att.dataUrl) { decodeDataUrlBitmap(att.dataUrl) }
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = att.name,
                                contentScale = ContentScale.Crop,
                                modifier =
                                    Modifier
                                        .size(160.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { onPreviewImage(bitmap) },
                            )
                        } else if (att.kind == "file" && att.assetId.isNotBlank()) {
                            CloudDocumentChip(att)
                        } else {
                            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.workColors.card2) {
                                Row(
                                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        if (att.kind == "image") Icons.Filled.Image else Icons.Filled.Description,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(att.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            if (message.content.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.workColors.pill,
                    modifier = Modifier.widthIn(max = 300.dp),
                ) {
                    Text(
                        message.content,
                        style =
                            MaterialTheme.typography.bodyLarge.copy(
                                fontSize = MaterialTheme.typography.bodyLarge.fontSize * chatScale,
                                lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * chatScale,
                            ),
                        color = MaterialTheme.workColors.pillInk,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = { clipboard.setText(AnnotatedString(message.content)) },
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = stringResource(Res.string.copy),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = stringResource(Res.string.cloud_chat_edit_resend),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (message.reasoning.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.workColors.card2,
                modifier = Modifier.fillMaxWidth().clickable { showReasoning = !showReasoning },
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(Res.string.cloud_chat_thinking),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            if (showReasoning) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    AnimatedVisibility(showReasoning) {
                        Text(
                            message.reasoning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }

        if (message.toolCalls.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                message.toolCalls.forEach { tc ->
                    Surface(shape = CircleShape, color = MaterialTheme.workColors.card2) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            when (tc.status) {
                                "running" -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp)
                                "failed" -> Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.workColors.red, modifier = Modifier.size(14.dp))
                                else -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.workColors.green, modifier = Modifier.size(14.dp))
                            }
                            Text(toolCallLabel(tc.name), style = MaterialTheme.typography.labelSmall)
                            if (tc.status == "running" && tc.progress > 0.0) {
                                Text("${(tc.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else if (tc.summary.isNotBlank()) {
                                Text(tc.summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else if (tc.status == "failed") {
                                Text(tc.error.ifBlank { stringResource(Res.string.cloud_chat_tool_failed) }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.workColors.red, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        if (message.attachments.isNotEmpty()) {
            message.attachments.forEach { att ->
                when (att.kind) {
                    "image" -> {
                        val cacheKey = att.assetId.ifBlank { CloudAssetCacheKey.fromUrl(att.assetUrl) }
                        val inlineBitmap = remember(att.dataUrl) { decodeDataUrlBitmap(att.dataUrl) }
                        var remoteBitmap by remember(cacheKey) { mutableStateOf(CloudBitmapMemoryCache.get(cacheKey)) }
                        var loadFailed by remember(cacheKey) { mutableStateOf(false) }
                        var retryNonce by remember(cacheKey) { mutableStateOf(0) }
                        LaunchedEffect(cacheKey, att.assetUrl, inlineBitmap, retryNonce) {
                            if (inlineBitmap != null || att.assetUrl.isBlank()) return@LaunchedEffect
                            if (retryNonce == 0 && remoteBitmap != null) return@LaunchedEffect
                            loadFailed = false
                            val loaded =
                                runCatching {
                                    val bytes = onLoadAssetBytes(att.assetUrl)
                                    if (bytes.isEmpty()) {
                                        null
                                    } else {
                                        withContext(Dispatchers.Default) { imageBitmapFromBytes(bytes) }
                                    }
                                }.getOrNull()
                            if (loaded != null) {
                                CloudBitmapMemoryCache.put(cacheKey, loaded)
                                remoteBitmap = loaded
                                loadFailed = false
                            } else {
                                loadFailed = true
                            }
                        }
                        val bitmap = inlineBitmap ?: remoteBitmap
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = stringResource(Res.string.cloud_chat_image_generated),
                                contentScale = ContentScale.Crop,
                                modifier =
                                    Modifier
                                        .widthIn(max = 260.dp)
                                        .heightIn(max = 260.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { onPreviewImage(bitmap) },
                            )
                        } else if (att.assetUrl.isNotBlank() && loadFailed) {
                            Box(
                                Modifier
                                    .size(width = 200.dp, height = 120.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.workColors.card2)
                                    .clickable {
                                        loadFailed = false
                                        retryNonce += 1
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(12.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        stringResource(Res.string.cloud_chat_image_retry),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        } else if (att.assetUrl.isNotBlank()) {
                            Box(
                                Modifier.size(width = 180.dp, height = 120.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.workColors.card2),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                    "video" -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.workColors.card2,
                            modifier = Modifier.fillMaxWidth().clickable(enabled = att.status != "running" && att.assetUrl.isNotBlank()) { onPreviewVideo(att) },
                        ) {
                            Row(
                                Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.astraviaExtra.pageBackground),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when (att.status) {
                                        "running" -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                        "failed" -> Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.workColors.red)
                                        else -> Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(att.title.ifBlank { att.name }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val subtitle =
                                        when (att.status) {
                                            "running" -> stringResource(Res.string.cloud_chat_video_generating)
                                            "failed" -> stringResource(Res.string.cloud_chat_video_failed)
                                            else -> if (att.durationSeconds > 0) "${stringResource(Res.string.cloud_chat_video_ready)} · ${att.durationSeconds}s" else stringResource(Res.string.cloud_chat_video_ready)
                                        }
                                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = if (att.status == "failed") MaterialTheme.workColors.red else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (att.status != "running" && att.assetUrl.isNotBlank()) {
                                    Surface(shape = CircleShape, color = MaterialTheme.workColors.pill) {
                                        Text(
                                            stringResource(Res.string.cloud_chat_video_play),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.workColors.pillInk,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    "pptx", "docx", "xlsx", "pdf" -> {
                        val badgeColor =
                            when (att.kind) {
                                "pptx" -> Color(0xFFEA580C)
                                "docx" -> Color(0xFF2563EB)
                                "xlsx" -> Color(0xFF16A34A)
                                "pdf" -> Color(0xFFDC2626)
                                else -> MaterialTheme.colorScheme.primary
                            }
                        val typeLabel =
                            when (att.kind) {
                                "pptx" -> stringResource(Res.string.cloud_chat_doc_pptx)
                                "docx" -> stringResource(Res.string.cloud_chat_doc_docx)
                                "xlsx" -> stringResource(Res.string.cloud_chat_doc_xlsx)
                                "pdf" -> stringResource(Res.string.cloud_chat_doc_pdf)
                                else -> att.kind.uppercase()
                            }
                        val sizeLabel =
                            att.sizeBytes.takeIf { it > 0L }?.let { bytes ->
                                val kb = (bytes / 1024L).coerceAtLeast(1L)
                                if (kb >= 1024L) "${((kb / 102.4).toInt() / 10.0)} MB" else "$kb KB"
                            }
                        val pagesLabel = att.pageCount.takeIf { it > 0 }?.let { stringResource(Res.string.cloud_chat_doc_pages, it) }
                        val meta = listOfNotNull(typeLabel, pagesLabel, sizeLabel).joinToString(" · ")
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.workColors.card2,
                            modifier = Modifier.fillMaxWidth().clickable { onPreviewArtifact(att) },
                        ) {
                            Row(
                                Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(badgeColor),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(att.kind.uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(att.title.ifBlank { att.name }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Surface(shape = CircleShape, color = MaterialTheme.workColors.pill) {
                                    Text(
                                        stringResource(Res.string.cloud_chat_doc_preview),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.workColors.pillInk,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                    "slides", "html", "svg", "chart" -> {
                        val kindLabel =
                            when (att.kind) {
                                "slides" -> stringResource(Res.string.cloud_chat_artifact_slides)
                                "chart" -> stringResource(Res.string.cloud_chat_artifact_chart)
                                "svg" -> stringResource(Res.string.cloud_chat_artifact_svg)
                                else -> stringResource(Res.string.cloud_chat_artifact_html)
                            }
                        val icon =
                            when (att.kind) {
                                "slides" -> Icons.Filled.Slideshow
                                "chart" -> Icons.Filled.BarChart
                                "svg" -> Icons.Filled.Image
                                else -> Icons.Filled.Language
                            }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.workColors.card2,
                            modifier = Modifier.fillMaxWidth().clickable { onPreviewArtifact(att) },
                        ) {
                            Row(
                                Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.astraviaExtra.pageBackground),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(icon, contentDescription = null)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(kindLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(att.title.ifBlank { att.name }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Surface(shape = CircleShape, color = MaterialTheme.workColors.pill) {
                                    Text(
                                        stringResource(Res.string.cloud_chat_artifact_preview),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.workColors.pillInk,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (message.content.isNotBlank()) {
            MarkdownContent(source = message.content)
        } else if (message.streaming && message.toolCalls.isEmpty() && message.attachments.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(
                    stringResource(if (isImageModel) Res.string.cloud_chat_generating_image else Res.string.cloud_chat_streaming),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        message.error?.takeIf { it.isNotBlank() }?.let { err ->
            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.workColors.red)
        }

        if (!message.streaming) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (message.content.isNotBlank()) {
                    IconButton(
                        onClick = onToggleReadAloud,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            if (isReadingAloud) Icons.Filled.Stop else Icons.Filled.VolumeUp,
                            contentDescription = stringResource(if (isReadingAloud) Res.string.chat_read_stop else Res.string.chat_read_aloud),
                            tint = if (isReadingAloud) MaterialTheme.workColors.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    IconButton(
                        onClick = { clipboard.setText(AnnotatedString(message.content)) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = stringResource(Res.string.copy),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onRegenerate,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(Res.string.cloud_chat_regenerate),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
                IconButton(
                    onClick = onReport,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Filled.Flag,
                        contentDescription = stringResource(Res.string.report_action),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudConversationSettingsSheet(
    title: String,
    systemPrompt: String,
    reasoningEffort: CloudReasoningEffort,
    marketSkills: List<CloudMarketSkill>,
    canRename: Boolean,
    canExport: Boolean,
    onReasoningEffort: (CloudReasoningEffort) -> Unit,
    onSave: (title: String, systemPrompt: String) -> Unit,
    onExport: () -> Unit,
    onDismiss: () -> Unit,
) {
    var draftTitle by remember(title) { mutableStateOf(title) }
    var draftPrompt by remember(systemPrompt) { mutableStateOf(systemPrompt) }
    val presets =
        listOf(
            stringResource(Res.string.cloud_agent_preset_general) to stringResource(Res.string.cloud_agent_preset_general_prompt),
            stringResource(Res.string.cloud_agent_preset_coding) to stringResource(Res.string.cloud_agent_preset_coding_prompt),
            stringResource(Res.string.cloud_agent_preset_writing) to stringResource(Res.string.cloud_agent_preset_writing_prompt),
            stringResource(Res.string.cloud_agent_preset_translate) to stringResource(Res.string.cloud_agent_preset_translate_prompt),
        )

    AstraviaSheet(onDismiss = onDismiss, title = stringResource(Res.string.cloud_chat_settings_title), expanded = true) { _ ->
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (canRename) {
                OutlinedTextField(
                    value = draftTitle,
                    onValueChange = { draftTitle = it },
                    label = { Text(stringResource(Res.string.cloud_chat_title_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(stringResource(Res.string.cloud_agent_reasoning_header), style = MaterialTheme.typography.labelMedium)
            Picker(
                listOf(
                    CloudReasoningEffort.Auto to Res.string.cloud_agent_effort_auto,
                    CloudReasoningEffort.Low to Res.string.cloud_agent_effort_low,
                    CloudReasoningEffort.Medium to Res.string.cloud_agent_effort_medium,
                    CloudReasoningEffort.High to Res.string.cloud_agent_effort_high,
                ).map { (effort, labelRes) ->
                    Segment(
                        label = stringResource(labelRes),
                        selected = reasoningEffort == effort,
                        tag = "chat.effort.${effort.wire}",
                        onSelect = { onReasoningEffort(effort) },
                    )
                },
            )
            Text(stringResource(Res.string.cloud_chat_system_prompt_label), style = MaterialTheme.typography.labelMedium)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEach { (label, prompt) ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.workColors.card2,
                        modifier = Modifier.clickable { draftPrompt = prompt },
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }
            }
            OutlinedTextField(
                value = draftPrompt,
                onValueChange = { draftPrompt = it },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            if (marketSkills.isNotEmpty()) {
                Text(stringResource(Res.string.cloud_chat_market_skills), style = MaterialTheme.typography.labelMedium)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    marketSkills.forEach { skill ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.workColors.card2,
                            modifier = Modifier.clickable { draftPrompt = skill.prompt.ifBlank { skill.description } },
                        ) {
                            Text(
                                skill.name,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
            if (canRename) {
                GlassCapsuleButton(
                    text = stringResource(Res.string.save),
                    prominent = true,
                    onClick = { onSave(draftTitle.trim(), draftPrompt.trim()) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (canExport) {
                GlassCapsuleButton(
                    text = stringResource(Res.string.cloud_chat_export_markdown),
                    onClick = onExport,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun toolCallLabel(name: String): String =
    when (name) {
        "web_search" -> stringResource(Res.string.cloud_chat_tool_web_search)
        "web_fetch" -> stringResource(Res.string.cloud_chat_tool_web_fetch)
        "generate_image" -> stringResource(Res.string.cloud_chat_tool_image_gen)
        "edit_image" -> stringResource(Res.string.cloud_chat_tool_image_edit)
        "generate_video" -> stringResource(Res.string.cloud_chat_tool_video_gen)
        "render_artifact" -> stringResource(Res.string.cloud_chat_tool_render_artifact)
        "create_pptx" -> stringResource(Res.string.cloud_chat_tool_create_pptx)
        "create_docx" -> stringResource(Res.string.cloud_chat_tool_create_docx)
        "create_xlsx" -> stringResource(Res.string.cloud_chat_tool_create_xlsx)
        "create_pdf" -> stringResource(Res.string.cloud_chat_tool_create_pdf)
        else -> name
    }

@Composable
internal fun CloudDocumentChip(attachment: CloudAttachment) {
    var preview by remember(attachment.assetId) { mutableStateOf(false) }
    val count = remember(attachment.textContent) { attachment.textContent.count { !it.isLowSurrogate() } }
    val summary = when {
        attachment.textStatus == "partial" && count > 0 -> stringResource(Res.string.cloud_document_partial, count)
        attachment.textStatus == "read" && count > 0 -> stringResource(Res.string.cloud_document_read, count)
        attachment.textStatus == "no_text" -> stringResource(Res.string.cloud_document_no_text)
        attachment.textStatus == "unreadable" -> stringResource(Res.string.cloud_document_unreadable)
        attachment.textStatus == "too_large" -> stringResource(Res.string.cloud_document_too_large)
        attachment.textStatus == "busy" -> stringResource(Res.string.cloud_document_busy)
        attachment.textStatus == "unsupported" -> stringResource(Res.string.cloud_document_unsupported)
        else -> stringResource(Res.string.cloud_document_unavailable)
    }
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.workColors.card2) {
        Column(Modifier.widthIn(max = 300.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(attachment.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (count > 0) {
                TextButton(onClick = { preview = true }) { Text(stringResource(Res.string.cloud_document_preview)) }
            }
        }
    }
    if (preview) {
        AstraviaSheet(onDismiss = { preview = false }, title = attachment.name, expanded = true) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(summary, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer { Text(attachment.textContent) }
            }
        }
    }
}
