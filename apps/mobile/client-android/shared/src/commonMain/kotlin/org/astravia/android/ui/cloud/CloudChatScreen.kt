package org.astravia.android.ui.cloud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudMessage
import org.astravia.android.domain.cloud.CloudModelOption
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.resources.Res
import org.astravia.android.resources.cloud_chat_greeting
import org.astravia.android.resources.cloud_chat_no_models
import org.astravia.android.resources.cloud_chat_placeholder
import org.astravia.android.resources.cloud_chat_prompt_1
import org.astravia.android.resources.cloud_chat_prompt_2
import org.astravia.android.resources.cloud_chat_prompt_3
import org.astravia.android.resources.cloud_chat_select_model
import org.astravia.android.resources.cloud_chat_send
import org.astravia.android.resources.cloud_chat_stop
import org.astravia.android.resources.cloud_chat_streaming
import org.astravia.android.resources.cloud_chat_subtitle
import org.astravia.android.resources.cloud_chat_switch_computer
import org.astravia.android.resources.cloud_chat_thinking
import org.astravia.android.resources.cloud_new_chat
import org.astravia.android.resources.copy
import org.astravia.android.ui.chat.MarkdownContent
import org.astravia.android.ui.design.AstraviaSheet
import org.astravia.android.ui.design.GlassSurface
import org.astravia.android.ui.design.springClickable
import org.astravia.android.ui.shell.DrawerButton
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.BotAvatar
import org.astravia.android.ui.work.workColors

@Composable
fun CloudChatScreen(
    state: CloudState,
    onOpenHome: () -> Unit,
    onNewChat: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onSwitchToComputer: () -> Unit,
    onClearError: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var modelSheetOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val lastMsgContent = state.messages.lastOrNull()?.content.orEmpty()
    LaunchedEffect(state.messages.size, lastMsgContent.length) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        state.activeModel?.displayName ?: stringResource(Res.string.cloud_chat_select_model),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                    Icon(Icons.Filled.UnfoldMore, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.weight(1f))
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
                            onSend(prompt)
                        },
                    )
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(state.messages, key = { it.id }) { msg ->
                            CloudMessageItem(msg)
                        }
                    }
                }
            }
        }

        // Error banner
        state.error?.takeIf { it.isNotBlank() }?.let { err ->
            Text(
                err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.workColors.red,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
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
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    if (input.isEmpty()) {
                        Text(
                            stringResource(Res.string.cloud_chat_placeholder),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth().testTag("cloud.composer"),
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
                    val canSend = input.isNotBlank()
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (canSend) MaterialTheme.workColors.pill else MaterialTheme.colorScheme.outlineVariant)
                            .clickable(enabled = canSend) {
                                val text = input
                                input = ""
                                onClearError()
                                onSend(text)
                            }
                            .testTag("cloud.send"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowUpward,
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
        CloudModelSheet(
            models = state.models,
            selectedModelId = state.activeModel?.modelId.orEmpty(),
            onSelect = {
                onSelectModel(it)
                modelSheetOpen = false
            },
            onDismiss = { modelSheetOpen = false },
        )
    }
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
        BotAvatar(size = 52.dp, asleep = false)
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(Res.string.cloud_chat_greeting),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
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
private fun CloudMessageItem(message: CloudMessage) {
    val isUser = message.role == "user"
    val clipboard = LocalClipboardManager.current
    var showReasoning by remember { mutableStateOf(false) }

    if (isUser) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.workColors.pill,
                modifier = Modifier.widthIn(max = 300.dp),
            ) {
                Text(
                    message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.workColors.pillInk,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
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

        if (message.content.isNotBlank()) {
            MarkdownContent(source = message.content)
        } else if (message.streaming) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(
                    stringResource(Res.string.cloud_chat_streaming),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        message.error?.takeIf { it.isNotBlank() }?.let { err ->
            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.workColors.red)
        }

        if (!message.streaming && message.content.isNotBlank()) {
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
    }
}

@Composable
private fun CloudModelSheet(
    models: List<CloudModelOption>,
    selectedModelId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AstraviaSheet(onDismiss = onDismiss, title = stringResource(Res.string.cloud_chat_select_model)) { _ ->
        if (models.isEmpty()) {
            Text(
                stringResource(Res.string.cloud_chat_no_models),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(models, key = { it.modelId }) { model ->
                    val selected = model.modelId == selectedModelId
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.workColors.card2 else MaterialTheme.astraviaExtra.pageBackground,
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(model.modelId) },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(model.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (model.vendor.isNotBlank()) {
                                    Text(
                                        model.vendor,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (selected) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.workColors.green)
                            }
                        }
                    }
                }
            }
        }
    }
}
