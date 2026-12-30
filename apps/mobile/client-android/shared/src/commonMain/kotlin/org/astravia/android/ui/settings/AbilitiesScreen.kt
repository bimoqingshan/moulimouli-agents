package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudMarketSkill
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.abilities_computer_offline
import org.astravia.android.resources.abilities_empty
import org.astravia.android.resources.abilities_filter_all
import org.astravia.android.resources.abilities_filter_bundle
import org.astravia.android.resources.abilities_filter_mcp
import org.astravia.android.resources.abilities_filter_plugin
import org.astravia.android.resources.abilities_filter_skill
import org.astravia.android.resources.abilities_search_hint
import org.astravia.android.resources.abilities_tab_computer
import org.astravia.android.resources.abilities_tab_market
import org.astravia.android.resources.abilities_title
import org.astravia.android.resources.abilities_use_now
import org.astravia.android.resources.back
import org.astravia.android.resources.skill_disabled
import org.astravia.android.resources.skill_enabled
import org.astravia.android.resources.skill_install_to_computer
import org.astravia.android.resources.skill_uninstall
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.design.withUniqueKeys
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.theme.astraviaExtra

private enum class AbilitiesTab { Market, Computer }

@Composable
fun AbilitiesScreen(
    marketSkills: List<CloudMarketSkill>,
    workState: MirrorState,
    onBack: () -> Unit,
    onLoadComputerSkills: () -> Unit,
    onUseMarketAbility: (CloudMarketSkill) -> Unit,
    onUseComputerSkill: (String) -> Unit,
    onUninstallComputerSkill: ((String) -> Unit)? = null,
    onToggleComputerSkill: ((String) -> Unit)? = null,
    onInstallMarketSkill: ((String) -> Unit)? = null,
) {
    var tab by remember { mutableStateOf(AbilitiesTab.Market) }
    var typeFilter by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(tab, workState.paired, workState.online) {
        if (tab == AbilitiesTab.Computer && workState.paired && workState.online) {
            onLoadComputerSkills()
        }
    }

    val filteredMarket =
        remember(marketSkills, typeFilter, query) {
            val q = query.trim().lowercase()
            marketSkills.filter { item ->
                val matchesType = typeFilter == "all" || item.type.equals(typeFilter, ignoreCase = true)
                val matchesQuery = q.isEmpty() || item.name.lowercase().contains(q) || item.description.lowercase().contains(q)
                matchesType && matchesQuery
            }
        }
    val computerSkills =
        remember(workState.skillCatalogs, query) {
            val q = query.trim().lowercase()
            val all = workState.skillCatalogs[""]?.options.orEmpty()
            if (q.isEmpty()) all else all.filter { it.displayName.lowercase().contains(q) || it.description.lowercase().contains(q) }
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
                stringResource(Res.string.abilities_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Picker(
                listOf(
                    Segment(stringResource(Res.string.abilities_tab_market), tab == AbilitiesTab.Market, "abilities.market") { tab = AbilitiesTab.Market },
                    Segment(stringResource(Res.string.abilities_tab_computer), tab == AbilitiesTab.Computer, "abilities.computer") { tab = AbilitiesTab.Computer },
                ),
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(Res.string.abilities_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            if (tab == AbilitiesTab.Market) {
                val filters =
                    listOf(
                        "all" to Res.string.abilities_filter_all,
                        "skill" to Res.string.abilities_filter_skill,
                        "plugin" to Res.string.abilities_filter_plugin,
                        "mcp" to Res.string.abilities_filter_mcp,
                        "bundle" to Res.string.abilities_filter_bundle,
                    )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    filters.forEach { (key, labelRes) ->
                        val active = typeFilter == key
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.clickable { typeFilter = key },
                        ) {
                            Text(
                                stringResource(labelRes),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }

        if (tab == AbilitiesTab.Market) {
            if (filteredMarket.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.abilities_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val keyedMarket = filteredMarket.withUniqueKeys { "${it.type}:${it.slug}" }
                    items(keyedMarket, key = { it.first }) { (_, item) ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val badgeColor =
                                    when (item.type) {
                                        "plugin" -> MouliBadgeColors.Violet
                                        "mcp" -> MouliBadgeColors.Teal
                                        "bundle" -> MouliBadgeColors.Orange
                                        else -> MouliBadgeColors.Blue
                                    }
                                SettingsIconBadge(Icons.Outlined.Layers, badgeColor, size = 38.dp)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(item.name, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (item.description.isNotBlank()) {
                                        Text(
                                            item.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    val meta =
                                        listOfNotNull(
                                            item.type.uppercase(),
                                            item.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                                            item.author.takeIf { it.isNotBlank() },
                                        ).joinToString(" · ")
                                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (onInstallMarketSkill != null && workState.paired && workState.online && workState.link.desktop?.workspaceAdmin == true && item.type.equals("skill", ignoreCase = true)) {
                                    androidx.compose.material3.OutlinedButton(
                                        onClick = { onInstallMarketSkill(item.slug) },
                                        shape = RoundedCornerShape(18.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text(stringResource(Res.string.skill_install_to_computer), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Button(
                                    onClick = { onUseMarketAbility(item) },
                                    shape = RoundedCornerShape(18.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(stringResource(Res.string.abilities_use_now), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (!workState.paired) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.abilities_computer_offline), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (computerSkills.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.abilities_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val keyedSkills = computerSkills.withUniqueKeys { it.id }
                    items(keyedSkills, key = { it.first }) { (_, skill) ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SettingsIconBadge(
                                    Icons.Outlined.Layers,
                                    if (skill.enabled) MouliBadgeColors.Blue else MouliBadgeColors.Slate,
                                    size = 36.dp,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(skill.displayName, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                                    if (skill.description.isNotBlank()) {
                                        Text(
                                            skill.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (skill.source.isNotBlank()) {
                                        val stateLabel =
                                            stringResource(
                                                if (skill.enabled) Res.string.skill_enabled else Res.string.skill_disabled,
                                            )
                                        Text("${skill.source} · $stateLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (onToggleComputerSkill != null && workState.link.desktop?.workspaceAdmin == true && skill.source != "builtin") {
                                    androidx.compose.material3.Switch(
                                        checked = skill.enabled,
                                        onCheckedChange = { onToggleComputerSkill(skill.name) },
                                    )
                                }
                                if (onUninstallComputerSkill != null && workState.link.desktop?.workspaceAdmin == true && skill.source != "builtin") {
                                    androidx.compose.material3.TextButton(onClick = { onUninstallComputerSkill(skill.name) }) {
                                        Text(stringResource(Res.string.skill_uninstall), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                Button(
                                    onClick = { onUseComputerSkill(skill.name) },
                                    shape = RoundedCornerShape(18.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(stringResource(Res.string.abilities_use_now), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
