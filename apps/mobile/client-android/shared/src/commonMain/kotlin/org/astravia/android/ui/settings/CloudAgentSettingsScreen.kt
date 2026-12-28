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
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudReasoningEffort
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.DEFAULT_CLOUD_SERVER_URL
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.cloud_agent_auto_expand_thinking
import org.astravia.android.resources.cloud_agent_default_model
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
import org.astravia.android.resources.cloud_agent_system_prompt_header
import org.astravia.android.resources.cloud_agent_system_prompt_hint
import org.astravia.android.resources.cloud_chat_image_tag
import org.astravia.android.resources.cloud_chat_market_skills
import org.astravia.android.resources.cloud_chat_no_models
import org.astravia.android.resources.cloud_settings_agent_title
import org.astravia.android.resources.save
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
    onSelectModel: (String) -> Unit,
    onReasoningEffort: (CloudReasoningEffort) -> Unit,
    onAutoExpandThinking: (Boolean) -> Unit,
    onDefaultSystemPrompt: (String) -> Unit,
    onServerUrl: (String) -> Unit,
) {
    var systemPrompt by remember(state.defaultSystemPrompt) { mutableStateOf(state.defaultSystemPrompt) }
    var serverInput by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var savedBanner by remember { mutableStateOf(false) }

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

            Section(header = stringResource(Res.string.cloud_agent_default_model)) {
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
                            state.models.forEach { model ->
                                val selected = model.modelId == state.activeModel?.modelId
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectModel(model.modelId) }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(model.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val meta =
                                            listOfNotNull(
                                                model.vendor.takeIf { it.isNotBlank() },
                                                if (model.category == "image") stringResource(Res.string.cloud_chat_image_tag) else null,
                                                if (model.reasoning) stringResource(Res.string.cloud_agent_reasoning_header) else null,
                                                model.contextWindow.takeIf { it > 0 }?.let { "${it / 1000}K" },
                                            ).joinToString(" · ")
                                        if (meta.isNotBlank()) {
                                            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    serverInput = DEFAULT_CLOUD_SERVER_URL
                                    onServerUrl(DEFAULT_CLOUD_SERVER_URL)
                                    savedBanner = true
                                },
                            ) { Text(stringResource(Res.string.cloud_agent_server_reset)) }
                            GlassCapsuleButton(
                                text = stringResource(Res.string.save),
                                prominent = true,
                                enabled = serverInput.trim().startsWith("http"),
                                onClick = {
                                    onServerUrl(serverInput.trim())
                                    savedBanner = true
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
