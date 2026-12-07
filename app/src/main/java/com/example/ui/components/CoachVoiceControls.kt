package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.GEMINI_VOICES
import com.example.ui.theme.RouteCyan
import com.example.ui.theme.SignalAmber

@Composable
fun CoachVoiceBar(
    selectedVoice: String,
    autoSpeakReplies: Boolean,
    isAudioActive: Boolean,
    onOpenVoicePicker: () -> Unit,
    onToggleAutoSpeak: (Boolean) -> Unit,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onOpenVoicePicker,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("gemini_voice_picker_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.RecordVoiceOver,
                    contentDescription = null,
                    tint = RouteCyan,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Voice: $selectedVoice")
            }

            FilterChip(
                selected = autoSpeakReplies,
                onClick = { onToggleAutoSpeak(!autoSpeakReplies) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("Auto-Speak") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = RouteCyan.copy(alpha = 0.2f),
                    selectedLabelColor = RouteCyan
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("auto_speak_toggle")
            )

            Spacer(modifier = Modifier.weight(1f))

            if (isAudioActive) {
                IconButton(
                    onClick = onStopSpeaking,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("stop_tts_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StopCircle,
                        contentDescription = "Stop voice playback",
                        tint = SignalAmber
                    )
                }
            }
        }
    }
}

@Composable
fun GeminiVoicePickerDialog(
    selectedVoice: String,
    ttsLoadingMessageId: String?,
    playingMessageId: String?,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose Gemini Voice") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GEMINI_VOICES.forEach { (voiceName, tone) ->
                    val previewId = "__preview_$voiceName"
                    val isSelected = voiceName == selectedVoice
                    val isLoading = ttsLoadingMessageId == previewId
                    val isPlaying = playingMessageId == previewId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectVoice(voiceName) }
                            .padding(vertical = 4.dp)
                            .testTag("voice_option_$voiceName"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { onSelectVoice(voiceName) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = voiceName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(
                                text = tone,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onPreviewVoice(voiceName) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("preview_voice_$voiceName")
                        ) {
                            when {
                                isLoading -> CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                isPlaying -> Icon(
                                    imageVector = Icons.Rounded.StopCircle,
                                    contentDescription = "Stop preview",
                                    tint = SignalAmber
                                )
                                else -> Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Preview $voiceName voice",
                                    tint = RouteCyan
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}
