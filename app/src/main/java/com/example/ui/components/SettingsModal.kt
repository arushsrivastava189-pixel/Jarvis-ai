package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.JarvisSettings
import com.example.data.LanguageCatalog
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanBright
import com.example.ui.theme.ArcCyanDim
import com.example.ui.theme.HudAlertRed
import com.example.ui.theme.HudAmber
import com.example.ui.theme.HudBorder
import com.example.ui.theme.HudDeepSpace
import com.example.ui.theme.HudNominalGreen
import com.example.ui.theme.HudPanel
import com.example.ui.theme.HudPanelElevated
import com.example.ui.theme.HudTextMuted
import com.example.ui.theme.HudTextPrimary
import com.example.ui.theme.HudTextSecondary
import com.example.ui.theme.HudVoid
import com.example.voice.VoiceOption
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsModal(
    settings: JarvisSettings,
    availableVoices: List<VoiceOption>,
    ttsReady: Boolean,
    ttsStatus: String,
    activeModelName: String,
    onToggleMute: () -> Unit,
    onPitchChange: (Float) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onSelectVoice: (String) -> Unit,
    onHonorificChange: (String) -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onTestVoice: () -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var honorificDraft by remember(settings.honorific) { mutableStateOf(settings.honorific) }
    val selectedLang = remember(settings.selectedLanguageCode) {
        LanguageCatalog.findByCode(settings.selectedLanguageCode)
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (honorificDraft.isNotBlank() && honorificDraft != settings.honorific) {
                onHonorificChange(honorificDraft)
            }
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = HudDeepSpace,
        contentColor = HudTextPrimary,
        scrimColor = HudVoid.copy(alpha = 0.72f),
        modifier = Modifier.testTag("settings_modal"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = ArcCyanBright,
                )
                Button(
                    onClick = {
                        if (honorificDraft.isNotBlank() && honorificDraft != settings.honorific) {
                            onHonorificChange(honorificDraft)
                        }
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ArcCyan,
                        contentColor = HudVoid,
                    ),
                    modifier = Modifier.testTag("settings_done_button"),
                ) {
                    Text(
                        text = stringResource(R.string.settings_done),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            // Firebase AI Logic + TTS status card
            Surface(
                color = HudPanel,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, HudBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = HudNominalGreen,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.settings_ai_status_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = HudTextPrimary,
                        )
                        Text(
                            text = stringResource(R.string.settings_ai_status_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = HudTextSecondary,
                        )
                        Text(
                            text = "CORE: ${activeModelName.uppercase(Locale.ROOT)} · ${ttsStatus.uppercase(Locale.ROOT)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ttsReady) ArcCyan else HudAmber,
                        )
                    }
                }
            }

            // 100+ Languages Selector Card
            Surface(
                color = HudPanel,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, ArcCyanDim),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDismiss()
                        onOpenLanguagePicker()
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = ArcCyanBright,
                            modifier = Modifier.size(22.dp),
                        )
                        Column {
                            Text(
                                text = "Language (${LanguageCatalog.allLanguages.size} Supported)",
                                style = MaterialTheme.typography.titleMedium,
                                color = HudTextPrimary,
                            )
                            Text(
                                text = "${selectedLang.englishName} · ${selectedLang.nativeName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ArcCyan,
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Choose language",
                        tint = HudTextSecondary,
                    )
                }
            }

            // Voice Output Mute Switch
            Surface(
                color = HudPanel,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, HudBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = if (settings.isMuted) {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = null,
                            tint = if (settings.isMuted) HudTextMuted else ArcCyan,
                            modifier = Modifier.size(22.dp),
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_voice_output),
                                style = MaterialTheme.typography.titleMedium,
                                color = HudTextPrimary,
                            )
                            Text(
                                text = if (settings.isMuted) "Muted — subtitles only" else "Spoken replies active",
                                style = MaterialTheme.typography.bodyMedium,
                                color = HudTextSecondary,
                            )
                        }
                    }
                    Switch(
                        checked = !settings.isMuted,
                        onCheckedChange = { onToggleMute() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = HudVoid,
                            checkedTrackColor = ArcCyan,
                            uncheckedThumbColor = HudTextSecondary,
                            uncheckedTrackColor = HudPanelElevated,
                        ),
                        modifier = Modifier.testTag("settings_voice_switch"),
                    )
                }
            }

            // Pitch & Speed Sliders
            Surface(
                color = HudPanel,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, HudBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_voice_pitch),
                            style = MaterialTheme.typography.titleMedium,
                            color = HudTextPrimary,
                        )
                        Text(
                            text = String.format(Locale.US, "%.2fx", settings.voicePitch),
                            style = MaterialTheme.typography.labelMedium,
                            color = ArcCyan,
                        )
                    }
                    Slider(
                        value = settings.voicePitch,
                        onValueChange = onPitchChange,
                        valueRange = 0.65f..1.20f,
                        colors = SliderDefaults.colors(
                            thumbColor = ArcCyanBright,
                            activeTrackColor = ArcCyan,
                            inactiveTrackColor = HudBorder,
                        ),
                        modifier = Modifier.testTag("pitch_slider"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_speech_rate),
                            style = MaterialTheme.typography.titleMedium,
                            color = HudTextPrimary,
                        )
                        Text(
                            text = String.format(Locale.US, "%.2fx", settings.speechRate),
                            style = MaterialTheme.typography.labelMedium,
                            color = ArcCyan,
                        )
                    }
                    Slider(
                        value = settings.speechRate,
                        onValueChange = onSpeechRateChange,
                        valueRange = 0.75f..1.35f,
                        colors = SliderDefaults.colors(
                            thumbColor = ArcCyanBright,
                            activeTrackColor = ArcCyan,
                            inactiveTrackColor = HudBorder,
                        ),
                        modifier = Modifier.testTag("rate_slider"),
                    )

                    OutlinedButton(
                        onClick = onTestVoice,
                        border = BorderStroke(1.dp, ArcCyanDim),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ArcCyanBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_voice_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.settings_test_voice),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            // Voice Profile selector
            if (availableVoices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = ArcCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.settings_voice_profile),
                            style = MaterialTheme.typography.titleMedium,
                            color = HudTextPrimary,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = settings.preferredVoiceName.isBlank(),
                            onClick = { onSelectVoice("") },
                            label = {
                                Text(
                                    text = "Auto (Best Installed)",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ArcCyanDim,
                                selectedLabelColor = ArcCyanBright,
                                containerColor = HudPanel,
                                labelColor = HudTextSecondary,
                            ),
                        )
                        availableVoices.forEach { voice ->
                            FilterChip(
                                selected = settings.preferredVoiceName == voice.name,
                                onClick = { onSelectVoice(voice.name) },
                                label = {
                                    Text(
                                        text = voice.displayLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ArcCyanDim,
                                    selectedLabelColor = ArcCyanBright,
                                    containerColor = HudPanel,
                                    labelColor = HudTextSecondary,
                                ),
                            )
                        }
                    }
                }
            }

            // Honorific customization
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.settings_honorific),
                    style = MaterialTheme.typography.titleMedium,
                    color = HudTextPrimary,
                )
                OutlinedTextField(
                    value = honorificDraft,
                    onValueChange = {
                        honorificDraft = it
                        if (it.isNotBlank()) onHonorificChange(it)
                    },
                    singleLine = true,
                    placeholder = { Text("Sir") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ArcCyan,
                        unfocusedBorderColor = HudBorder,
                        focusedTextColor = HudTextPrimary,
                        unfocusedTextColor = HudTextPrimary,
                        cursorColor = ArcCyan,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("honorific_input"),
                )
            }

            HorizontalDivider(color = HudBorder)

            OutlinedButton(
                onClick = {
                    onClearHistory()
                    onDismiss()
                },
                border = BorderStroke(1.dp, HudAlertRed.copy(alpha = 0.6f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = HudAlertRed),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("clear_memory_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.settings_clear_memory),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
