package org.astravia.android.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.app.TextScale
import org.astravia.android.app.ThemeMode
import org.astravia.android.resources.Res
import org.astravia.android.resources.appearance
import org.astravia.android.resources.appearance_font_large
import org.astravia.android.resources.appearance_font_size
import org.astravia.android.resources.appearance_font_small
import org.astravia.android.resources.appearance_font_standard
import org.astravia.android.resources.appearance_font_xlarge
import org.astravia.android.resources.appearance_preview_assistant
import org.astravia.android.resources.appearance_preview_header
import org.astravia.android.resources.appearance_preview_user
import org.astravia.android.resources.appearance_title
import org.astravia.android.resources.back
import org.astravia.android.resources.theme_dark
import org.astravia.android.resources.theme_light
import org.astravia.android.resources.theme_system
import org.astravia.android.ui.design.MouliBrandAvatar
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

@Composable
fun AppearanceSettingsScreen(
    themeMode: ThemeMode,
    textScale: TextScale,
    onThemeMode: (ThemeMode) -> Unit,
    onTextScale: (TextScale) -> Unit,
    onBack: () -> Unit,
) {
    val extra = MaterialTheme.astraviaExtra

    Column(
        Modifier
            .fillMaxSize()
            .background(extra.pageBackground)
            .statusBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
            }
            Text(
                stringResource(Res.string.appearance_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(Res.string.appearance_preview_header),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SettingsCard {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Surface(
                            shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                            color = MaterialTheme.workColors.pill,
                        ) {
                            Text(
                                stringResource(Res.string.appearance_preview_user),
                                fontSize = (15f * textScale.factor).sp,
                                lineHeight = (22f * textScale.factor).sp,
                                color = MaterialTheme.workColors.pillInk,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        MouliBrandAvatar(size = 28.dp, showBackdrop = true)
                        Surface(
                            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                            color = MaterialTheme.workColors.card2,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(Res.string.appearance_preview_assistant),
                                fontSize = (15f * textScale.factor).sp,
                                lineHeight = (22f * textScale.factor).sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }

            Text(
                stringResource(Res.string.appearance_font_size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SettingsCard {
                Box(Modifier.padding(14.dp)) {
                    Picker(
                        listOf(
                            TextScale.Small to Res.string.appearance_font_small,
                            TextScale.Standard to Res.string.appearance_font_standard,
                            TextScale.Large to Res.string.appearance_font_large,
                            TextScale.ExtraLarge to Res.string.appearance_font_xlarge,
                        ).map { (scale, labelRes) ->
                            Segment(
                                label = stringResource(labelRes),
                                selected = textScale == scale,
                                tag = "appearance.scale.${scale.name.lowercase()}",
                                onSelect = { onTextScale(scale) },
                            )
                        },
                    )
                }
            }

            Text(
                stringResource(Res.string.appearance),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SettingsCard {
                Box(Modifier.padding(14.dp)) {
                    Picker(
                        listOf(
                            ThemeMode.System to Res.string.theme_system,
                            ThemeMode.Light to Res.string.theme_light,
                            ThemeMode.Dark to Res.string.theme_dark,
                        ).map { (mode, labelRes) ->
                            Segment(
                                label = stringResource(labelRes),
                                selected = themeMode == mode,
                                tag = "settings.theme.${mode.name.lowercase()}",
                                onSelect = { onThemeMode(mode) },
                            )
                        },
                    )
                }
            }
        }
    }
}
