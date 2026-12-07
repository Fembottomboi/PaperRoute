package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.LanguageRule
import com.example.data.model.MessageRole
import com.example.data.model.TrainerMessage
import com.example.data.model.TurnBehavior
import com.example.ui.components.CoachVoiceBar
import com.example.ui.components.GeminiVoicePickerDialog
import com.example.ui.components.rememberVoiceInputActions
import com.example.ui.state.AiTaskState
import com.example.ui.state.UiState
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RouteCyan
import com.example.ui.theme.SignalAmber

@Composable
fun TrainerScreen(
    rulesState: UiState<List<LanguageRule>>,
    messagesState: UiState<List<TrainerMessage>>,
    trainerBusy: Boolean,
    aiTaskState: AiTaskState,
    hasActiveRoute: Boolean,
    selectedVoice: String,
    autoSpeakReplies: Boolean,
    ttsLoadingMessageId: String?,
    playingMessageId: String?,
    onSaveRule: (String, String, TurnBehavior, String) -> Unit,
    onUpdateRule: (String, String, String, TurnBehavior, String) -> Unit,
    onDeleteRule: (String) -> Unit,
    onSeedCommonRules: () -> Unit,
    onSendTrainerMessage: (String) -> Unit,
    onApplyProposedRule: (TrainerMessage) -> Unit,
    onRedecodeActiveRoute: () -> Unit,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onToggleAutoSpeak: (Boolean) -> Unit,
    onSpeakMessage: (String, String) -> Unit,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Rule Dictionary, 1 = AI Trainer Chat
    var showRuleDialog by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<LanguageRule?>(null) }

    val rules = (rulesState as? UiState.Success)?.data ?: emptyList()
    val messages = (messagesState as? UiState.Success)?.data ?: emptyList()

    Column(modifier = modifier.fillMaxSize()) {
        // Header + Mode Switcher
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Route Language",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Teach Gemini your sheet shorthand & turn rules",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (hasActiveRoute) {
                    FilledTonalButton(
                        onClick = onRedecodeActiveRoute,
                        enabled = aiTaskState !is AiTaskState.Running,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("redecode_active_route_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Re-Decode")
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("trainer_dictionary_tab")
                ) {
                    Text("Rule Dictionary (${rules.size})")
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("trainer_chat_tab")
                ) {
                    Text("AI Chat Coach")
                }
            }

            if (aiTaskState is AiTaskState.Running) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = aiTaskState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = RouteCyan
                    )
                }
            } else if (aiTaskState is AiTaskState.Success) {
                Text(
                    text = aiTaskState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = EmeraldSuccess
                )
            }
        }

        if (selectedTab == 0) {
            RuleDictionaryPane(
                rules = rules,
                onAddRule = {
                    editingRule = null
                    showRuleDialog = true
                },
                onEditRule = { rule ->
                    editingRule = rule
                    showRuleDialog = true
                },
                onDeleteRule = onDeleteRule,
                onSeedCommonRules = onSeedCommonRules,
                modifier = Modifier.weight(1f)
            )
        } else {
            TrainerChatPane(
                messages = messages,
                trainerBusy = trainerBusy,
                selectedVoice = selectedVoice,
                autoSpeakReplies = autoSpeakReplies,
                ttsLoadingMessageId = ttsLoadingMessageId,
                playingMessageId = playingMessageId,
                onSendMessage = onSendTrainerMessage,
                onApplyProposedRule = onApplyProposedRule,
                onSelectVoice = onSelectVoice,
                onPreviewVoice = onPreviewVoice,
                onToggleAutoSpeak = onToggleAutoSpeak,
                onSpeakMessage = onSpeakMessage,
                onStopSpeaking = onStopSpeaking,
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (showRuleDialog) {
        RuleEditorDialog(
            existing = editingRule,
            onDismiss = { showRuleDialog = false },
            onConfirm = { token, meaning, behavior, example ->
                val target = editingRule
                if (target == null) {
                    onSaveRule(token, meaning, behavior, example)
                } else {
                    onUpdateRule(target.id, token, meaning, behavior, example)
                }
                showRuleDialog = false
            }
        )
    }
}

@Composable
private fun RuleDictionaryPane(
    rules: List<LanguageRule>,
    onAddRule: () -> Unit,
    onEditRule: (LanguageRule) -> Unit,
    onDeleteRule: (String) -> Unit,
    onSeedCommonRules: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onAddRule,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalAmber,
                        contentColor = Color(0xFF1F1600)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("add_rule_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Shorthand Rule", fontWeight = FontWeight.Bold)
                }

                if (rules.isEmpty()) {
                    OutlinedButton(
                        onClick = onSeedCommonRules,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("seed_common_rules_button")
                    ) {
                        Text("Load Starters")
                    }
                }
            }
        }

        if (rules.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "No Custom Shorthand Rules Yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Add symbols your route sheet uses (like XL, XR, VL, M-ON, <, >, or gate-code prefixes), or tap 'Load Starters' to pre-fill common newspaper router codes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(rules, key = { it.id }) { rule ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rule_card_${rule.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = SignalAmber.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = rule.token,
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalAmber,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rule.meaning,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = rule.turnBehaviorEnum.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = RouteCyan,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            if (rule.exampleLine.isNotBlank()) {
                                Text(
                                    text = "Ex: ${rule.exampleLine}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { onEditRule(rule) },
                            modifier = Modifier.testTag("edit_rule_${rule.id}")
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit rule")
                        }
                        IconButton(
                            onClick = { onDeleteRule(rule.id) },
                            modifier = Modifier.testTag("delete_rule_${rule.id}")
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete rule",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrainerChatPane(
    messages: List<TrainerMessage>,
    trainerBusy: Boolean,
    selectedVoice: String,
    autoSpeakReplies: Boolean,
    ttsLoadingMessageId: String?,
    playingMessageId: String?,
    onSendMessage: (String) -> Unit,
    onApplyProposedRule: (TrainerMessage) -> Unit,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onToggleAutoSpeak: (Boolean) -> Unit,
    onSpeakMessage: (String, String) -> Unit,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var showVoicePicker by remember { mutableStateOf(false) }
    var isListening by remember { mutableStateOf(false) }
    var voiceNotice by remember { mutableStateOf("") }

    val voiceActions = rememberVoiceInputActions(
        onListeningChanged = { isListening = it },
        onPartialText = { partial -> input = partial },
        onFinalText = { spoken ->
            input = ""
            onSendMessage(spoken)
        },
        onNotice = { voiceNotice = it }
    )

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceNotice = ""
            voiceActions.start()
        } else {
            voiceNotice = "Microphone permission denied. Type your rule or allow mic in Settings."
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        CoachVoiceBar(
            selectedVoice = selectedVoice,
            autoSpeakReplies = autoSpeakReplies,
            isAudioActive = ttsLoadingMessageId != null || playingMessageId != null,
            onOpenVoicePicker = { showVoicePicker = true },
            onToggleAutoSpeak = onToggleAutoSpeak,
            onStopSpeaking = onStopSpeaking
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = RouteCyan)
                                Text(
                                    text = "Teach Your AI Route Coach",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Explain how your paper sheets write turns or correct a stop. For example: \"On my sheet, XL means cross-street left and <STREET means approach from the left.\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                val isUser = msg.roleEnum == MessageRole.USER
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isUser) {
                                SignalAmber.copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(0.9f)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isUser) "You" else "PressRoute AI ($selectedVoice)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isUser) SignalAmber else RouteCyan
                                )
                                if (!isUser) {
                                    val isLoadingAudio = ttsLoadingMessageId == msg.id
                                    val isPlayingAudio = playingMessageId == msg.id
                                    IconButton(
                                        onClick = { onSpeakMessage(msg.id, msg.text) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("tts_button_${msg.id}")
                                    ) {
                                        when {
                                            isLoadingAudio -> CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                            isPlayingAudio -> Icon(
                                                imageVector = Icons.Rounded.StopCircle,
                                                contentDescription = "Stop speaking",
                                                tint = SignalAmber
                                            )
                                            else -> Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                                contentDescription = "Speak reply with $selectedVoice",
                                                tint = RouteCyan
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            if (!msg.proposedRuleToken.isNullOrBlank() && !msg.proposedRuleMeaning.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = "Proposed Rule: ${msg.proposedRuleToken}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SignalAmber
                                        )
                                        Text(
                                            text = msg.proposedRuleMeaning,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        if (msg.ruleApplied) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(16.dp))
                                                Text(
                                                    text = "Saved to Dictionary",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = EmeraldSuccess
                                                )
                                            }
                                        } else {
                                            Button(
                                                onClick = { onApplyProposedRule(msg) },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = RouteCyan,
                                                    contentColor = Color(0xFF001F29)
                                                ),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("apply_proposed_rule_${msg.id}")
                                            ) {
                                                Text("Save Rule to Dictionary", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (trainerBusy) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("AI is learning your rule...", style = MaterialTheme.typography.bodySmall, color = RouteCyan)
                    }
                }
            }
        }

        if (isListening || voiceNotice.isNotBlank()) {
            Surface(
                color = if (isListening) RouteCyan.copy(alpha = 0.14f) else SignalAmber.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isListening) "Listening... Speak your route rule now" else voiceNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isListening) RouteCyan else SignalAmber,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = {
                        if (isListening) {
                            voiceActions.stop()
                        } else {
                            onStopSpeaking()
                            val hasMic = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasMic) {
                                voiceActions.start()
                            } else {
                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    enabled = !trainerBusy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("trainer_voice_input_button")
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isListening) "Stop voice input" else "Speak rule with microphone",
                        tint = if (isListening) MaterialTheme.colorScheme.error else RouteCyan
                    )
                }

                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Teach a shorthand code or tap mic...") },
                    maxLines = 3,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("trainer_chat_input")
                )

                IconButton(
                    onClick = {
                        val toSend = input.trim()
                        if (toSend.isNotEmpty()) {
                            input = ""
                            onSendMessage(toSend)
                        }
                    },
                    enabled = input.isNotBlank() && !trainerBusy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("trainer_chat_send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send to AI Trainer",
                        tint = SignalAmber
                    )
                }
            }
        }
    }

    if (showVoicePicker) {
        GeminiVoicePickerDialog(
            selectedVoice = selectedVoice,
            ttsLoadingMessageId = ttsLoadingMessageId,
            playingMessageId = playingMessageId,
            onSelectVoice = onSelectVoice,
            onPreviewVoice = onPreviewVoice,
            onDismiss = { showVoicePicker = false }
        )
    }
}

@Composable
private fun RuleEditorDialog(
    existing: LanguageRule?,
    onDismiss: () -> Unit,
    onConfirm: (String, String, TurnBehavior, String) -> Unit
) {
    var token by remember(existing) { mutableStateOf(existing?.token ?: "") }
    var meaning by remember(existing) { mutableStateOf(existing?.meaning ?: "") }
    var behavior by remember(existing) { mutableStateOf(existing?.turnBehaviorEnum ?: TurnBehavior.LEFT) }
    var example by remember(existing) { mutableStateOf(existing?.exampleLine ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Teach Route Shorthand" else "Edit Shorthand Rule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Symbol / Token (e.g. XL, VL, M-ON)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("rule_token_input")
                )
                OutlinedTextField(
                    value = meaning,
                    onValueChange = { meaning = it },
                    label = { Text("Plain-English Meaning") },
                    modifier = Modifier.fillMaxWidth().testTag("rule_meaning_input")
                )
                Text("Turn / Note Behavior", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(TurnBehavior.entries) { item ->
                        FilterChip(
                            selected = behavior == item,
                            onClick = { behavior = item },
                            label = { Text(item.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = example,
                    onValueChange = { example = it },
                    label = { Text("Example Line (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("rule_example_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(token, meaning, behavior, example) },
                enabled = token.isNotBlank() && meaning.isNotBlank(),
                modifier = Modifier.testTag("rule_save_confirm_button")
            ) {
                Text("Save Rule")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
