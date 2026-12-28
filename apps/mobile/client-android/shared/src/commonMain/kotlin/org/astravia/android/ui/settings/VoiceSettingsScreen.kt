package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.voice_auto_read
import org.astravia.android.resources.voice_auto_read_hint
import org.astravia.android.resources.voice_rate_fast
import org.astravia.android.resources.voice_rate_faster
import org.astravia.android.resources.voice_rate_header
import org.astravia.android.resources.voice_rate_normal
import org.astravia.android.resources.voice_rate_slow
import org.astravia.android.resources.voice_sample_text
import org.astravia.android.resources.voice_test_button
import org.astravia.android.resources.voice_test_stop
import org.astravia.android.resources.voice_title
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.rememberReadAloud

@Composable
fun VoiceSettingsScreen(
    voiceAutoRead: Boolean,
    voiceRate: Float,
    onVoiceAutoRead: (Boolean) -> Unit,
    onVoiceRate: (Float) -> Unit,
    onBack: () -> Unit,
) {
    val readAloud = rememberReadAloud()
    val sampleText = stringResource(Res.string.voice_sample_text)
    val playingSample = readAloud.speakingId == "voice.sample"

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
                stringResource(Res.string.voice_title),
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
            SettingsCard {
                SettingsToggleRow(
                    leading = { SettingsIconBadge(Icons.Filled.VolumeUp, MouliBadgeColors.Violet) },
                    title = stringResource(Res.string.voice_auto_read),
                    checked = voiceAutoRead,
                    onCheckedChange = onVoiceAutoRead,
                )
                Text(
                    stringResource(Res.string.voice_auto_read_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 60.dp, end = 16.dp, bottom = 14.dp),
                )
            }

            Text(
                stringResource(Res.string.voice_rate_header),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SettingsCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Picker(
                        listOf(
                            0.8f to Res.string.voice_rate_slow,
                            1.0f to Res.string.voice_rate_normal,
                            1.2f to Res.string.voice_rate_fast,
                            1.4f to Res.string.voice_rate_faster,
                        ).map { (rate, labelRes) ->
                            Segment(
                                label = stringResource(labelRes),
                                selected = abs(voiceRate - rate) < 0.08f,
                                tag = "voice.rate.$rate",
                                onSelect = { onVoiceRate(rate) },
                            )
                        },
                    )
                    Button(
                        onClick = {
                            if (playingSample) {
                                readAloud.stop()
                            } else {
                                readAloud.speak("voice.sample", sampleText, voiceRate)
                            }
                        },
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (playingSample) Icons.Filled.Stop else Icons.Filled.VolumeUp,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.size(0.dp))
                            Text(stringResource(if (playingSample) Res.string.voice_test_stop else Res.string.voice_test_button))
                        }
                    }
                }
            }
        }
    }
}
