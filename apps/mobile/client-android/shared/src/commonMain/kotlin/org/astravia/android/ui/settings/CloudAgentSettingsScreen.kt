package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudReasoningEffort
import org.astravia.android.domain.cloud.CloudServerChange
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.app.showSchedulePush
import org.astravia.android.ui.LocalAppContainer
import org.astravia.android.ui.cloud.SchedulePushOption
import org.astravia.android.domain.cloud.DEFAULT_CLOUD_SERVER_URL
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.cloud_agent_auto_expand_thinking
import org.astravia.android.resources.cloud_agent_default_chat_model
import org.astravia.android.resources.cloud_agent_default_image_model
import org.astravia.android.resources.cloud_agent_default_models_header
import org.astravia.android.resources.cloud_agent_default_models_hint
import org.astravia.android.resources.cloud_agent_default_video_model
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
import org.astravia.android.resources.cloud_agent_saved
import org.astravia.android.resources.cloud_agent_server_header
import org.astravia.android.resources.cloud_agent_server_reset
import org.astravia.android.resources.cloud_agent_server_switch_confirm
import org.astravia.android.resources.cloud_agent_server_switch_message
import org.astravia.android.resources.cloud_agent_server_switch_title
import org.astravia.android.resources.cloud_agent_system_prompt_header
import org.astravia.android.resources.cloud_agent_system_prompt_hint
import org.astravia.android.resources.cloud_chat_market_skills
import org.astravia.android.resources.cloud_chat_no_models
import org.astravia.android.resources.cloud_model_auto_selected
import org.astravia.android.resources.cloud_settings_agent_title
import org.astravia.android.resources.save
import org.astravia.android.ui.cloud.CloudCategorizedModelPickerSheet
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.GlassCapsuleButton
import org.astravia.android.ui.design.GlassCircleButton
import org.astravia.android.ui.design.form.FormMetrics
import org.astravia.android.ui.design.form.Section
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.design.form.custom
import org.astravia.android.ui.design.form.picker
import org.astravia.android.ui.design.form.toggle
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

@Composable
fun CloudAgentSettingsScreen(
    state: CloudState,
    onBack: () -> Unit,
    onSetDefaultTextModel: (String) -> Unit,
    onSetDefaultImageModel: (String) -> Unit,
    onSetDefaultVideoModel: (String) -> Unit,
    onReasoningEffort: (CloudReasoningEffort) -> Unit,
    onAutoExpandThinking: (Boolean) -> Unit,
    onDefaultSystemPrompt: (String) -> Unit,
    onChangeServer: (CloudServerChange, Boolean) -> Boolean,
) {
    var systemPrompt by remember(state.defaultSystemPrompt) { mutableStateOf(state.defaultSystemPrompt) }
    var serverInput by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var savedBanner by remember { mutableStateOf(false) }
    var pickingCategory by remember { mutableStateOf<String?>(null) }

    var pendingServer by remember(state.serverUrl, state.authenticated, state.user?.id) { mutableStateOf<CloudServerChange?>(null) }

    fun applyServer(change: CloudServerChange, confirmed: Boolean) {
        savedBanner = onChangeServer(change, confirmed)
        if (savedBanner) serverInput = change.target
    }

    fun requestServer(input: String) {
        val change = CloudServerChange(state, input)
        if (change.requiresSignOut) pendingServer = change else applyServer(change, confirmed = false)
    }

    pendingServer?.let { change ->
        AstraviaConfirmDialog(
            title = stringResource(Res.string.cloud_agent_server_switch_title),
            message = stringResource(Res.string.cloud_agent_server_switch_message, change.target),
            confirmLabel = stringResource(Res.string.cloud_agent_server_switch_confirm),
            onConfirm = {
                pendingServer = null
                applyServer(change, confirmed = true)
            },
            onDismiss = { pendingServer = null },
        )
    }

    val presets =
        listOf(
            stringResource(Res.string.cloud_agent_preset_general) to stringResource(Res.string.cloud_agent_preset_general_prompt),
            stringResource(Res.string.cloud_agent_preset_coding) to stringResource(Res.string.cloud_agent_preset_coding_prompt),
            stringResource(Res.string.cloud_agent_preset_writing) to stringResource(Res.string.cloud_agent_preset_writing_prompt),
            stringResource(Res.string.cloud_agent_preset_translate) to stringResource(Res.string.cloud_agent_preset_translate_prompt),
        )

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.astraviaExtra.pageBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            GlassCircleButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.back), onClick = onBack, size = 44.dp, tag = "agent.back")
        }
        Text(
            stringResource(Res.string.cloud_settings_agent_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() },
        )

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(FormMetrics.SectionGap)) {
            if (savedBanner) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.workColors.card2, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(Res.string.cloud_agent_saved),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.workColors.green,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (state.showSchedulePush) SchedulePushOption(state, LocalAppContainer.current.schedulePush)
            Section(header = stringResource(Res.string.cloud_agent_reasoning_header)) {
                picker(
                    listOf(
                        CloudReasoningEffort.Auto to Res.string.cloud_agent_effort_auto,
                        CloudReasoningEffort.Low to Res.string.cloud_agent_effort_low,
                        CloudReasoningEffort.Medium to Res.string.cloud_agent_effort_medium,
                        CloudReasoningEffort.High to Res.string.cloud_agent_effort_high,
                    ).map { (effort, labelRes) ->
                        Segment(
                            label = stringResource(labelRes),
                            selected = state.reasoningEffort == effort,
                            tag = "agent.effort.${effort.wire}",
                            onSelect = { onReasoningEffort(effort) },
                        )
                    },
                )
                toggle(
                    stringResource(Res.string.cloud_agent_auto_expand_thinking),
                    state.autoExpandThinking,
                    onCheckedChange = onAutoExpandThinking,
                )
            }

            Section(header = stringResource(Res.string.cloud_agent_system_prompt_header)) {
                custom {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(Res.string.cloud_agent_system_prompt_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            presets.forEach { (label, prompt) ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.workColors.card2,
                                    modifier = Modifier.clickable {
                                        systemPrompt = prompt
                                        onDefaultSystemPrompt(prompt)
                                        savedBanner = true
                                    },
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = systemPrompt,
                            onValueChange = {
                                systemPrompt = it
                                savedBanner = false
                            },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (state.marketSkills.isNotEmpty()) {
                            Text(
                                stringResource(Res.string.cloud_chat_market_skills),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                state.marketSkills.forEach { skill ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.workColors.card2,
                                        modifier = Modifier.clickable {
                                            val next = skill.prompt.ifBlank { skill.description }
                                            systemPrompt = next
                                            onDefaultSystemPrompt(next)
                                            savedBanner = true
                                        },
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
                        GlassCapsuleButton(
                            text = stringResource(Res.string.save),
                            prominent = true,
                            onClick = {
                                onDefaultSystemPrompt(systemPrompt.trim())
                                savedBanner = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Section(
                header = stringResource(Res.string.cloud_agent_default_models_header),
                footer = stringResource(Res.string.cloud_agent_default_models_hint),
            ) {
                if (state.models.isEmpty()) {
                    custom {
                        Text(
                            stringResource(Res.string.cloud_chat_no_models),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    custom {
                        Column(Modifier.fillMaxWidth()) {
                            val rows =
                                listOf(
                                    Triple(
                                        "text",
                                        stringResource(Res.string.cloud_agent_default_chat_model),
                                        state.activeDefaultTextModel?.displayName,
                                    ),
                                    Triple(
                                        "image",
                                        stringResource(Res.string.cloud_agent_default_image_model),
                                        state.activeDefaultImageModel?.displayName,
                                    ),
                                    Triple(
                                        "video",
                                        stringResource(Res.string.cloud_agent_default_video_model),
                                        state.activeDefaultVideoModel?.displayName,
                                    ),
                                )
                            rows.forEach { (cat, label, value) ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { pickingCategory = cat }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        value ?: stringResource(Res.string.cloud_model_auto_selected),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                    )
                                    Icon(
                                        Icons.Filled.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Section(header = stringResource(Res.string.cloud_agent_server_header)) {
                custom {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = serverInput,
                            onValueChange = {
                                serverInput = it
                                savedBanner = false
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth().testTag("agent.server.url"),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { requestServer(DEFAULT_CLOUD_SERVER_URL) },
                            ) { Text(stringResource(Res.string.cloud_agent_server_reset)) }
                            GlassCapsuleButton(
                                text = stringResource(Res.string.save),
                                prominent = true,
                                enabled = serverInput.trim().startsWith("http"),
                                tag = "agent.server.save",
                                onClick = { requestServer(serverInput) },
                            )
                        }
                    }
                }
            }
        }
    }

    val activeCat = pickingCategory
    if (activeCat != null) {
        val pickerTitle =
            when (activeCat) {
                "image" -> stringResource(Res.string.cloud_agent_default_image_model)
                "video" -> stringResource(Res.string.cloud_agent_default_video_model)
                else -> stringResource(Res.string.cloud_agent_default_chat_model)
            }
        CloudCategorizedModelPickerSheet(
            models = state.models,
            selectedTextModelId = state.activeModel?.modelId.orEmpty(),
            defaultTextModelId = state.activeDefaultTextModel?.modelId.orEmpty(),
            defaultImageModelId = state.activeDefaultImageModel?.modelId.orEmpty(),
            defaultVideoModelId = state.activeDefaultVideoModel?.modelId.orEmpty(),
            lockedCategory = activeCat,
            title = pickerTitle,
            onSelectCategoryModel = { category, modelId ->
                when (category) {
                    "image" -> onSetDefaultImageModel(modelId)
                    "video" -> onSetDefaultVideoModel(modelId)
                    else -> onSetDefaultTextModel(modelId)
                }
                savedBanner = true
                pickingCategory = null
            },
            onDismiss = { pickingCategory = null },
        )
    }
}
