package org.astravia.android.ui.settings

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.work.FileNames
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ResourceCategory
import org.astravia.android.domain.work.ResourceConversationGroup
import org.astravia.android.domain.work.ResourceGroupMode
import org.astravia.android.domain.work.ResourceLibraryCatalog
import org.astravia.android.domain.work.ResourceLibraryItem
import org.astravia.android.domain.work.ResourceOrigin
import org.astravia.android.domain.work.ResourceSource
import org.astravia.android.domain.work.ResourceSourceFilter
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.close
import org.astravia.android.resources.cloud_chat_untitled
import org.astravia.android.resources.files_open_with
import org.astravia.android.resources.files_share
import org.astravia.android.resources.resources_category_all
import org.astravia.android.resources.resources_category_code
import org.astravia.android.resources.resources_category_document
import org.astravia.android.resources.resources_category_image
import org.astravia.android.resources.resources_category_other
import org.astravia.android.resources.resources_category_video
import org.astravia.android.resources.resources_computer_offline_hint
import org.astravia.android.resources.resources_computer_unsupported_hint
import org.astravia.android.resources.resources_delete
import org.astravia.android.resources.resources_delete_confirm
import org.astravia.android.resources.resources_empty
import org.astravia.android.resources.resources_empty_hint
import org.astravia.android.resources.resources_group_conversation
import org.astravia.android.resources.resources_group_timeline
import org.astravia.android.resources.resources_items_count
import org.astravia.android.resources.resources_open_conversation
import org.astravia.android.resources.resources_origin_file
import org.astravia.android.resources.resources_origin_generated
import org.astravia.android.resources.resources_origin_upload
import org.astravia.android.resources.resources_search_placeholder
import org.astravia.android.resources.resources_source_all
import org.astravia.android.resources.resources_source_cloud
import org.astravia.android.resources.resources_source_computer
import org.astravia.android.resources.resources_title
import org.astravia.android.ui.chat.MarkdownContent
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.design.withUniqueKeys
import org.astravia.android.ui.media.imageBitmapFromBytes
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.FilePreviewScreen
import org.astravia.android.ui.work.FileSource
import org.astravia.android.ui.work.rememberFileExport

@Composable
fun ResourceLibraryScreen(
    cloudState: CloudState,
    workState: MirrorState,
    onRefreshCloud: () -> Unit,
    onRefreshDesktop: () -> Unit,
    onDeleteCloudResource: (String) -> Unit,
    onLoadCloudBytes: suspend (String) -> ByteArray,
    fileSourceFor: (String) -> FileSource,
    onOpenCloudConversation: (String) -> Unit,
    onOpenDesktopSession: (String) -> Unit,
    onBack: () -> Unit,
) {
    var sourceFilter by remember { mutableStateOf(ResourceSourceFilter.All) }
    var category by remember { mutableStateOf(ResourceCategory.All) }
    var groupMode by remember { mutableStateOf(ResourceGroupMode.Timeline) }
    var query by remember { mutableStateOf("") }
    var previewCloudItem by remember { mutableStateOf<ResourceLibraryItem?>(null) }
    var previewDesktopItem by remember { mutableStateOf<ResourceLibraryItem?>(null) }
    var deletingItem by remember { mutableStateOf<ResourceLibraryItem?>(null) }

    val refreshAll = {
        onRefreshCloud()
        onRefreshDesktop()
    }

    LaunchedEffect(cloudState.authenticated, workState.online, workState.link.desktop?.resources) {
        refreshAll()
    }

    val allItems =
        remember(cloudState.cloudResources, workState.resources) {
            ResourceLibraryCatalog.merge(cloud = cloudState.cloudResources, desktop = workState.resources)
        }
    val counts =
        remember(allItems, sourceFilter, query) {
            ResourceLibraryCatalog.counts(allItems, source = sourceFilter, query = query)
        }
    val filteredItems =
        remember(allItems, sourceFilter, category, query) {
            ResourceLibraryCatalog.filter(allItems, source = sourceFilter, category = category, query = query)
        }
    val groupedItems =
        remember(filteredItems) {
            ResourceLibraryCatalog.groupByConversation(filteredItems)
        }

    val computerHint =
        when {
            sourceFilter == ResourceSourceFilter.Cloud -> null
            !workState.paired || !workState.online -> stringResource(Res.string.resources_computer_offline_hint)
            workState.link.desktop?.resources != true -> stringResource(Res.string.resources_computer_unsupported_hint)
            else -> null
        }

    val useMediaGrid =
        groupMode == ResourceGroupMode.Timeline &&
            (category == ResourceCategory.Image || category == ResourceCategory.Video)
    val isLoading = (cloudState.loadingResources || workState.loadingResources) && allItems.isEmpty()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.astraviaExtra.pageBackground)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top Bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
            }
            Text(
                text = stringResource(Res.string.resources_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    groupMode =
                        if (groupMode == ResourceGroupMode.Timeline) {
                            ResourceGroupMode.Conversation
                        } else {
                            ResourceGroupMode.Timeline
                        }
                },
            ) {
                Icon(
                    if (groupMode == ResourceGroupMode.Timeline) Icons.Outlined.ViewAgenda else Icons.Outlined.Schedule,
                    contentDescription =
                        stringResource(
                            if (groupMode == ResourceGroupMode.Timeline) {
                                Res.string.resources_group_conversation
                            } else {
                                Res.string.resources_group_timeline
                            },
                        ),
                )
            }
            IconButton(onClick = refreshAll) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
            }
        }

        // Search
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(Res.string.resources_search_placeholder)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )

        // Source Picker
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Picker(
                options =
                    listOf(
                        Segment(stringResource(Res.string.resources_source_all), sourceFilter == ResourceSourceFilter.All, "res.src.all") {
                            sourceFilter = ResourceSourceFilter.All
                        },
                        Segment(stringResource(Res.string.resources_source_cloud), sourceFilter == ResourceSourceFilter.Cloud, "res.src.cloud") {
                            sourceFilter = ResourceSourceFilter.Cloud
                        },
                        Segment(stringResource(Res.string.resources_source_computer), sourceFilter == ResourceSourceFilter.Computer, "res.src.computer") {
                            sourceFilter = ResourceSourceFilter.Computer
                        },
                    ),
            )
        }

        // Category Chips with counts
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ResourceCategory.entries.forEach { cat ->
                val count = counts[cat] ?: 0
                val label = categoryLabel(cat)
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = {
                        Text(if (count > 0) "$label $count" else label, maxLines = 1)
                    },
                )
            }
        }

        if (computerHint != null && sourceFilter == ResourceSourceFilter.Computer) {
            Text(
                text = computerHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.astraviaExtra.secondaryText,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        when {
            isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            filteredItems.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                        Column(
                            Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Outlined.FolderCopy,
                                contentDescription = null,
                                tint = MaterialTheme.astraviaExtra.secondaryText,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(stringResource(Res.string.resources_empty), style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = computerHint ?: stringResource(Res.string.resources_empty_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.astraviaExtra.secondaryText,
                            )
                        }
                    }
                }
            }
            useMediaGrid -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    gridItems(filteredItems, key = { it.id }) { item ->
                        ResourceMediaCard(
                            item = item,
                            onLoadCloudBytes = onLoadCloudBytes,
                            onOpen = {
                                if (item.source == ResourceSource.Computer) {
                                    previewDesktopItem = item
                                } else {
                                    previewCloudItem = item
                                }
                            },
                            onOpenConversation = {
                                if (item.source == ResourceSource.Cloud) {
                                    onOpenCloudConversation(item.conversationId)
                                } else {
                                    onOpenDesktopSession(item.conversationId)
                                }
                            },
                            onDelete =
                                if (item.source == ResourceSource.Cloud && item.deletable) {
                                    { deletingItem = item }
                                } else {
                                    null
                                },
                        )
                    }
                }
            }
            groupMode == ResourceGroupMode.Conversation -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val keyedGroups = groupedItems.withUniqueKeys { it.key }
                    items(keyedGroups, key = { it.first }) { (_, group) ->
                        ResourceGroupCard(
                            group = group,
                            onLoadCloudBytes = onLoadCloudBytes,
                            onOpenConversation = {
                                if (group.source == ResourceSource.Cloud) {
                                    onOpenCloudConversation(group.conversationId)
                                } else {
                                    onOpenDesktopSession(group.conversationId)
                                }
                            },
                            onOpenItem = { item ->
                                if (item.source == ResourceSource.Computer) {
                                    previewDesktopItem = item
                                } else {
                                    previewCloudItem = item
                                }
                            },
                            onDeleteItem = { item -> deletingItem = item },
                        )
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (computerHint != null) {
                        item(key = "hint") {
                            Text(
                                text = computerHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.astraviaExtra.secondaryText,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    }
                    items(filteredItems, key = { it.id }) { item ->
                        ResourceRowCard(
                            item = item,
                            showConversation = true,
                            onLoadCloudBytes = onLoadCloudBytes,
                            onOpen = {
                                if (item.source == ResourceSource.Computer) {
                                    previewDesktopItem = item
                                } else {
                                    previewCloudItem = item
                                }
                            },
                            onOpenConversation = {
                                if (item.source == ResourceSource.Cloud) {
                                    onOpenCloudConversation(item.conversationId)
                                } else {
                                    onOpenDesktopSession(item.conversationId)
                                }
                            },
                            onDelete =
                                if (item.source == ResourceSource.Cloud && item.deletable) {
                                    { deletingItem = item }
                                } else {
                                    null
                                },
                        )
                    }
                }
            }
        }
    }

    previewDesktopItem?.let { item ->
        FilePreviewScreen(
            source = fileSourceFor(item.conversationId),
            href = item.desktopPath,
            onDismiss = { previewDesktopItem = null },
        )
    }

    previewCloudItem?.let { item ->
        CloudResourcePreviewDialog(
            item = item,
            onLoadBytes = onLoadCloudBytes,
            onDismiss = { previewCloudItem = null },
        )
    }

    deletingItem?.let { target ->
        AstraviaConfirmDialog(
            title = target.displayName,
            message = stringResource(Res.string.resources_delete_confirm),
            confirmLabel = stringResource(Res.string.resources_delete),
            onConfirm = {
                if (target.cloudAssetId.isNotBlank()) {
                    onDeleteCloudResource(target.cloudAssetId)
                }
                deletingItem = null
            },
            onDismiss = { deletingItem = null },
        )
    }
}

@Composable
private fun ResourceGroupCard(
    group: ResourceConversationGroup,
    onLoadCloudBytes: suspend (String) -> ByteArray,
    onOpenConversation: () -> Unit,
    onOpenItem: (ResourceLibraryItem) -> Unit,
    onDeleteItem: (ResourceLibraryItem) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (group.source == ResourceSource.Cloud) Icons.Outlined.Cloud else Icons.Outlined.DesktopWindows,
                    contentDescription = null,
                    tint = MaterialTheme.astraviaExtra.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = group.title.ifBlank { stringResource(Res.string.cloud_chat_untitled) },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(Res.string.resources_items_count, group.items.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.astraviaExtra.secondaryText,
                )
                if (group.conversationId.isNotBlank()) {
                    TextButton(onClick = onOpenConversation, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text(stringResource(Res.string.resources_open_conversation), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            group.items.forEach { item ->
                ResourceRowCard(
                    item = item,
                    showConversation = false,
                    onLoadCloudBytes = onLoadCloudBytes,
                    onOpen = { onOpenItem(item) },
                    onOpenConversation = onOpenConversation,
                    onDelete =
                        if (item.source == ResourceSource.Cloud && item.deletable) {
                            { onDeleteItem(item) }
                        } else {
                            null
                        },
                )
            }
        }
    }
}

@Composable
private fun ResourceRowCard(
    item: ResourceLibraryItem,
    showConversation: Boolean,
    onLoadCloudBytes: suspend (String) -> ByteArray,
    onOpen: () -> Unit,
    onOpenConversation: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val sourceLabel =
        stringResource(
            if (item.source == ResourceSource.Cloud) {
                Res.string.resources_source_cloud
            } else {
                Res.string.resources_source_computer
            },
        )
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpen),
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ResourceThumb(item = item, size = 42.dp, onLoadCloudBytes = onLoadCloudBytes)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta =
                    buildList {
                        add(sourceLabel)
                        if (item.sizeBytes > 0) add(formatResourceSize(item.sizeBytes))
                        add(originLabel(item.origin))
                    }.joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.astraviaExtra.secondaryText,
                    maxLines = 1,
                )
                if (showConversation && item.conversationTitle.isNotBlank()) {
                    Text(
                        text = item.conversationTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.astraviaExtra.secondaryText.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (item.conversationId.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.resources_open_conversation)) },
                            onClick = {
                                menuOpen = false
                                onOpenConversation()
                            },
                        )
                    }
                    if (onDelete != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.resources_delete), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourceMediaCard(
    item: ResourceLibraryItem,
    onLoadCloudBytes: suspend (String) -> ByteArray,
    onOpen: () -> Unit,
    onOpenConversation: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val sourceLabel =
        stringResource(
            if (item.source == ResourceSource.Cloud) {
                Res.string.resources_source_cloud
            } else {
                Res.string.resources_source_computer
            },
        )
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(categoryColor(item.category).copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap by produceCloudBitmap(item, onLoadCloudBytes)
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap!!,
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        categoryIcon(item.category),
                        contentDescription = null,
                        tint = categoryColor(item.category),
                        modifier = Modifier.size(30.dp),
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(sourceLabel, color = Color.White, fontSize = 10.sp)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.conversationTitle.isNotBlank()) {
                        Text(
                            text = item.conversationTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.astraviaExtra.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (item.conversationId.isNotBlank()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.resources_open_conversation)) },
                                onClick = {
                                    menuOpen = false
                                    onOpenConversation()
                                },
                            )
                        }
                        if (onDelete != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.resources_delete), color = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourceThumb(
    item: ResourceLibraryItem,
    size: androidx.compose.ui.unit.Dp,
    onLoadCloudBytes: suspend (String) -> ByteArray,
) {
    if (item.source == ResourceSource.Cloud && item.category == ResourceCategory.Image) {
        val bitmap by produceCloudBitmap(item, onLoadCloudBytes)
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(RoundedCornerShape(10.dp)),
            )
            return
        }
    }
    SettingsIconBadge(
        icon = categoryIcon(item.category),
        containerColor = categoryColor(item.category),
        size = size,
    )
}

@OptIn(ExperimentalEncodingApi::class)
@Composable
private fun produceCloudBitmap(
    item: ResourceLibraryItem,
    onLoadCloudBytes: suspend (String) -> ByteArray,
) = produceState<ImageBitmap?>(initialValue = null, item.id, item.cloudAssetUrl, item.cloudDataUrl) {
    if (item.source != ResourceSource.Cloud || item.category != ResourceCategory.Image) {
        value = null
        return@produceState
    }
    if (item.cloudDataUrl.startsWith("data:")) {
        val b64 = item.cloudDataUrl.substringAfter(',', "")
        if (b64.isNotEmpty()) {
            value = runCatching { imageBitmapFromBytes(Base64.decode(b64)) }.getOrNull()
            return@produceState
        }
    }
    if (item.cloudAssetUrl.isNotBlank()) {
        value = runCatching { imageBitmapFromBytes(onLoadCloudBytes(item.cloudAssetUrl)) }.getOrNull()
    }
}

@OptIn(ExperimentalEncodingApi::class)
@Composable
private fun CloudResourcePreviewDialog(
    item: ResourceLibraryItem,
    onLoadBytes: suspend (String) -> ByteArray,
    onDismiss: () -> Unit,
) {
    val export = rememberFileExport()
    val scope = rememberCoroutineScope()
    var bytes by remember(item.id) { mutableStateOf<ByteArray?>(null) }
    var text by remember(item.id) { mutableStateOf(item.cloudTextContent) }
    var loading by remember(item.id) { mutableStateOf(false) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(item.id) {
        if (item.cloudTextContent.isNotEmpty()) {
            bytes = item.cloudTextContent.encodeToByteArray()
            text = item.cloudTextContent
            return@LaunchedEffect
        }
        if (item.cloudDataUrl.startsWith("data:")) {
            val b64 = item.cloudDataUrl.substringAfter(',', "")
            if (b64.isNotEmpty()) {
                bytes = runCatching { Base64.decode(b64) }.getOrNull()
            }
            return@LaunchedEffect
        }
        val target = item.cloudAssetUrl
        if (target.isBlank()) return@LaunchedEffect
        loading = true
        try {
            val loaded = onLoadBytes(target)
            bytes = loaded
            val ext = FileNames.extensionOf(item.name)
            if (item.category == ResourceCategory.Code || ext in setOf("md", "markdown", "mdx", "txt", "html", "htm")) {
                text = loaded.decodeToString()
            }
        } catch (e: Throwable) {
            error = e.message
        } finally {
            loading = false
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.astraviaExtra.pageBackground)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                }
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                bytes?.let { data ->
                    IconButton(onClick = { scope.launch { export.open(item.name, item.mimeType, data) } }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(Res.string.files_open_with))
                    }
                    IconButton(onClick = { scope.launch { export.share(item.name, item.mimeType, data) } }) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(Res.string.files_share))
                    }
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    loading -> CircularProgressIndicator()
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                    item.category == ResourceCategory.Image && bytes != null -> {
                        val bmp = remember(bytes) { runCatching { imageBitmapFromBytes(bytes!!) }.getOrNull() }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = item.displayName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().padding(12.dp),
                            )
                        }
                    }
                    text.isNotBlank() -> {
                        val ext = FileNames.extensionOf(item.name)
                        if (ext in setOf("md", "markdown", "mdx")) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                                MarkdownContent(text)
                            }
                        } else {
                            SelectionContainer {
                                Text(
                                    text = text,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                                )
                            }
                        }
                    }
                    bytes != null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp),
                        ) {
                            SettingsIconBadge(icon = categoryIcon(item.category), containerColor = categoryColor(item.category), size = 56.dp)
                            Text(item.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(formatResourceSize(item.sizeBytes.takeIf { it > 0 } ?: bytes!!.size.toLong()), color = MaterialTheme.astraviaExtra.secondaryText)
                            TextButton(onClick = { scope.launch { export.open(item.name, item.mimeType, bytes!!) } }) {
                                Text(stringResource(Res.string.files_open_with))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun categoryLabel(category: ResourceCategory): String =
    when (category) {
        ResourceCategory.All -> stringResource(Res.string.resources_category_all)
        ResourceCategory.Image -> stringResource(Res.string.resources_category_image)
        ResourceCategory.Video -> stringResource(Res.string.resources_category_video)
        ResourceCategory.Document -> stringResource(Res.string.resources_category_document)
        ResourceCategory.Code -> stringResource(Res.string.resources_category_code)
        ResourceCategory.Other -> stringResource(Res.string.resources_category_other)
    }

@Composable
private fun originLabel(origin: ResourceOrigin): String =
    when (origin) {
        ResourceOrigin.Upload -> stringResource(Res.string.resources_origin_upload)
        ResourceOrigin.Generated, ResourceOrigin.ToolMedia -> stringResource(Res.string.resources_origin_generated)
        ResourceOrigin.ToolFile, ResourceOrigin.ReplyLink -> stringResource(Res.string.resources_origin_file)
    }

private fun categoryIcon(category: ResourceCategory): ImageVector =
    when (category) {
        ResourceCategory.All -> Icons.Outlined.FolderCopy
        ResourceCategory.Image -> Icons.Outlined.Image
        ResourceCategory.Video -> Icons.Outlined.VideoFile
        ResourceCategory.Document -> Icons.Outlined.Description
        ResourceCategory.Code -> Icons.Outlined.Code
        ResourceCategory.Other -> Icons.Outlined.InsertDriveFile
    }

private fun categoryColor(category: ResourceCategory): Color =
    when (category) {
        ResourceCategory.All -> MouliBadgeColors.Slate
        ResourceCategory.Image -> MouliBadgeColors.Blue
        ResourceCategory.Video -> MouliBadgeColors.Violet
        ResourceCategory.Document -> MouliBadgeColors.Orange
        ResourceCategory.Code -> MouliBadgeColors.Teal
        ResourceCategory.Other -> MouliBadgeColors.Slate
    }

private fun formatResourceSize(bytes: Long): String =
    when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> {
            val tenths = (bytes * 10L) / (1024L * 1024L)
            "${tenths / 10}.${tenths % 10} MB"
        }
    }
