package org.astravia.android.ui.cloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.cloud.CloudModelCatalogGrouper
import org.astravia.android.domain.cloud.CloudModelOption
import org.astravia.android.resources.Res
import org.astravia.android.resources.cloud_agent_reasoning_header
import org.astravia.android.resources.cloud_chat_image_tag
import org.astravia.android.resources.cloud_chat_model_group_image
import org.astravia.android.resources.cloud_chat_model_group_text
import org.astravia.android.resources.cloud_chat_model_group_video
import org.astravia.android.resources.cloud_chat_no_models
import org.astravia.android.resources.cloud_chat_select_model
import org.astravia.android.resources.cloud_chat_video_tag
import org.astravia.android.resources.cloud_model_default_badge
import org.astravia.android.resources.cloud_model_search_hint
import org.astravia.android.resources.cloud_model_vendor_other
import org.astravia.android.ui.design.AstraviaSheet
import org.astravia.android.ui.design.withUniqueKeys
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors
import org.jetbrains.compose.resources.stringResource

/**
 * Reusable model picker sheet organized as Category -> Vendor Root Directory -> Models.
 * In chat mode ([lockedCategory] == null), selecting an image or video model updates the
 * default media model without replacing the active text chat model.
 */
@Composable
fun CloudCategorizedModelPickerSheet(
    models: List<CloudModelOption>,
    selectedTextModelId: String,
    defaultTextModelId: String,
    defaultImageModelId: String,
    defaultVideoModelId: String,
    lockedCategory: String? = null,
    title: String? = null,
    onSelectCategoryModel: (category: String, modelId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val availableCategories =
        remember(models, lockedCategory) {
            if (lockedCategory != null) {
                listOf(lockedCategory)
            } else {
                listOf("text", "image", "video").filter { cat -> models.any { it.category == cat } }
                    .ifEmpty { listOf("text") }
            }
        }
    var activeCategory by remember(availableCategories, lockedCategory) {
        mutableStateOf(lockedCategory ?: availableCategories.firstOrNull() ?: "text")
    }
    var query by remember { mutableStateOf("") }
    var expandedVendors by remember(activeCategory) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    val otherVendorLabel = stringResource(Res.string.cloud_model_vendor_other)
    val categoryModels = remember(models, activeCategory) { models.filter { it.category == activeCategory } }
    val vendorGroups =
        remember(categoryModels, query, otherVendorLabel) {
            CloudModelCatalogGrouper.groupByVendor(categoryModels, query, otherVendorLabel)
        }
    val currentCheckedId =
        when (activeCategory) {
            "image" -> defaultImageModelId
            "video" -> defaultVideoModelId
            else -> if (lockedCategory != null) defaultTextModelId else selectedTextModelId
        }
    val currentDefaultId =
        when (activeCategory) {
            "image" -> defaultImageModelId
            "video" -> defaultVideoModelId
            else -> defaultTextModelId
        }

    AstraviaSheet(
        onDismiss = onDismiss,
        title = title ?: stringResource(Res.string.cloud_chat_select_model),
    ) { _ ->
        if (models.isEmpty()) {
            Text(
                stringResource(Res.string.cloud_chat_no_models),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
            return@AstraviaSheet
        }

        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            if (lockedCategory == null && availableCategories.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableCategories.forEach { cat ->
                        val selected = cat == activeCategory
                        val label =
                            when (cat) {
                                "image" -> stringResource(Res.string.cloud_chat_model_group_image)
                                "video" -> stringResource(Res.string.cloud_chat_model_group_video)
                                else -> stringResource(Res.string.cloud_chat_model_group_text)
                            }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.workColors.pill else MaterialTheme.workColors.card2,
                            modifier = Modifier.weight(1f).clickable { activeCategory = cat },
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (selected) MaterialTheme.workColors.pillInk else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(Res.string.cloud_model_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            )

            LazyColumn(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (vendorGroups.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(Res.string.cloud_chat_no_models),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    vendorGroups.forEach { group ->
                        val containsActive = group.models.any { it.modelId == currentCheckedId || it.modelId == currentDefaultId }
                        val defaultExpanded = query.isNotBlank() || vendorGroups.size <= 2 || containsActive
                        val isExpanded = expandedVendors[group.vendor] ?: defaultExpanded

                        item(key = "vendor-${activeCategory}-${group.vendor}") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.workColors.card2,
                                modifier =
                                    Modifier.fillMaxWidth().clickable {
                                        expandedVendors = expandedVendors + (group.vendor to !isExpanded)
                                    },
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Filled.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        group.vendor,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        group.models.size.toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                    )
                                    Icon(
                                        if (isExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        if (isExpanded) {
                            val keyed = group.models.withUniqueKeys { "${activeCategory}-${group.vendor}-${it.modelId}" }
                            items(keyed, key = { it.first }) { (_, model) ->
                                val isSelected = model.modelId == currentCheckedId
                                val isDefault = model.modelId == currentDefaultId && currentDefaultId.isNotBlank()
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) MaterialTheme.workColors.card2 else MaterialTheme.astraviaExtra.pageBackground,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp)
                                            .clickable { onSelectCategoryModel(activeCategory, model.modelId) },
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    model.displayName,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                if (isDefault) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = MaterialTheme.workColors.green.copy(alpha = 0.14f),
                                                    ) {
                                                        Text(
                                                            stringResource(Res.string.cloud_model_default_badge),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.workColors.green,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            val meta =
                                                listOfNotNull(
                                                    model.modelId.takeIf { it != model.displayName },
                                                    when (model.category) {
                                                        "image" -> stringResource(Res.string.cloud_chat_image_tag)
                                                        "video" -> stringResource(Res.string.cloud_chat_video_tag)
                                                        else -> null
                                                    },
                                                    if (model.reasoning) stringResource(Res.string.cloud_agent_reasoning_header) else null,
                                                    model.contextWindow.takeIf { it > 0 }?.let { "${it / 1000}K" },
                                                ).joinToString(" · ")
                                            if (meta.isNotBlank()) {
                                                Text(
                                                    meta,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        if (isSelected) {
                                            Spacer(Modifier.width(8.dp))
                                            Icon(
                                                Icons.Filled.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.workColors.green,
                                                modifier = Modifier.size(18.dp),
                                            )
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
}
