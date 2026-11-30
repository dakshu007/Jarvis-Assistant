package com.jarvis.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.core.model.PlanStepStatus
import com.jarvis.core.model.VoiceEngineStage
import com.jarvis.core.ui.GlassCard
import com.jarvis.core.ui.JarvisIcons
import com.jarvis.core.ui.JarvisOrb
import com.jarvis.core.ui.JarvisPalette
import com.jarvis.core.ui.LiveWaveform
import com.jarvis.core.ui.SectionHeader
import com.jarvis.core.ui.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    onOpenVoiceMode: () -> Unit,
    onOpenConversation: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.briefing?.greeting ?: "At your service, ${state.settings.personality.formOfAddress}.",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val snap = state.contextSnapshot
                    Text(
                        text = if (snap != null) "${snap.localDateFormatted} • ${snap.localTimeFormatted} • ${snap.networkStatus}"
                        else "Personal AI Assistant",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(JarvisIcons.Settings, contentDescription = "Open Settings")
                }
            }
        }

        // Status Pills
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(
                    label = if (state.wakeStatus.active) "Wake Word Ready" else "Wake Word Standby Off",
                    icon = JarvisIcons.Radio,
                    tint = if (state.wakeStatus.active) JarvisPalette.VerifiedEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.settings.privacyMode) {
                    StatusPill("Privacy Mode", JarvisIcons.EyeOff, JarvisPalette.WarningAmber)
                }
                if (state.settings.offlineMode) {
                    StatusPill("Offline Core", JarvisIcons.Wifi, JarvisPalette.SoftIce)
                }
                state.contextSnapshot?.let { snap ->
                    StatusPill("${snap.batteryPercent}% Battery", JarvisIcons.Zap, JarvisPalette.ElectricCyan)
                }
            }
        }

        // Interactive JARVIS Orb Hero Card
        item {
            GlassCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    JarvisOrb(
                        stage = state.voiceState.stage,
                        audioLevel = maxOf(state.voiceState.inputLevel, state.voiceState.outputLevel),
                        size = 168.dp,
                        onClick = { viewModel.onOrbTap() }
                    )
                    Spacer(Modifier.height(10.dp))
                    LiveWaveform(
                        level = maxOf(state.voiceState.inputLevel, state.voiceState.outputLevel),
                        isActive = state.voiceState.stage == VoiceEngineStage.LISTENING ||
                            state.voiceState.stage == VoiceEngineStage.SPEAKING
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = state.voiceState.statusMessage,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val caption = state.voiceState.partialTranscript.ifBlank { state.voiceState.assistantCaption }
                    if (caption.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = caption,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onOpenVoiceMode,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(JarvisIcons.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Voice Mode")
                        }
                        FilledTonalButton(
                            onClick = onOpenConversation,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(JarvisIcons.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ask / Type")
                        }
                    }
                }
            }
        }

        // Wake Word & Weather / Upcoming Context
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Always-Ready Wake Word", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = state.wakeStatus.diagnosticSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.wakeStatus.active,
                        onCheckedChange = { viewModel.toggleWakeWordStandby() }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Floating Quick Orb", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Optional overlay trigger across apps",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.settings.floatingBubbleEnabled,
                        onCheckedChange = { viewModel.toggleFloatingBubble() }
                    )
                }
            }
        }

        // Daily Intelligence Briefing
        item {
            val brief = state.briefing
            if (brief != null) {
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader("Daily Intelligence", brief.weatherLine ?: "Local briefing ready")
                        FilledTonalButton(
                            onClick = { viewModel.speakDailyBriefing() },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(JarvisIcons.VolumeOn, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Brief Me")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = brief.summaryText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    state.contextSnapshot?.nextCalendarEvent?.let { ev ->
                        Spacer(Modifier.height(8.dp))
                        StatusPill("Next: $ev", JarvisIcons.Calendar, JarvisPalette.SoftIce)
                    }
                }
            }
        }

        // Quick Actions
        item {
            SectionHeader("Quick Actions", "Direct verified device & assistant controls")
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Call Mom" to "Call Mom",
                    "Flashlight On" to "Turn on flashlight",
                    "Battery Status" to "What's my battery percentage?",
                    "Notifications" to "Read important notifications",
                    "Focus 50m" to "Start focus routine",
                    "What's on Screen?" to "What's on my screen?",
                    "Open YouTube" to "Open YouTube",
                    "Explain Last Action" to "What did you just do?"
                ).forEach { (label, prompt) ->
                    AssistChip(
                        onClick = { viewModel.runQuickPrompt(prompt) },
                        label = { Text(label) },
                        leadingIcon = { Icon(JarvisIcons.Zap, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }
        }

        // Predictive Suggestions
        if (state.suggestions.isNotEmpty()) {
            item {
                SectionHeader("Predictive Suggestions", "Opt-in contextual actions")
            }
            items(state.suggestions, key = { it.id }) { sug ->
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sug.title, style = MaterialTheme.typography.titleMedium)
                            Text(sug.reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.runQuickPrompt(sug.prompt) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Run")
                        }
                    }
                }
            }
        }

        // Recent Activity
        if (state.recentAudit.isNotEmpty()) {
            item {
                SectionHeader("Recent Activity", "Latest verified tool outcomes")
            }
            items(state.recentAudit, key = { it.id }) { item ->
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.actionTitle, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(
                            text = item.status.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = when (item.status) {
                                com.jarvis.core.model.ActionStatus.COMPLETED -> JarvisPalette.VerifiedEmerald
                                com.jarvis.core.model.ActionStatus.FAILED -> JarvisPalette.DangerRed
                                else -> JarvisPalette.WarningAmber
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(item.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun VoiceModeScreen(
    onExitVoiceMode: () -> Unit,
    onSwitchToText: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingText.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                label = "${state.voiceState.activeSttProvider.name.replace('_', ' ')} • ${state.voiceState.activeTtsProvider.name.replace('_', ' ')}",
                icon = JarvisIcons.Radio,
                tint = JarvisPalette.ElectricCyan
            )
            OutlinedButton(
                onClick = onExitVoiceMode,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(JarvisIcons.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("End")
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            JarvisOrb(
                stage = state.voiceState.stage,
                audioLevel = maxOf(state.voiceState.inputLevel, state.voiceState.outputLevel),
                size = 220.dp,
                onClick = { viewModel.onOrbTap() }
            )
            Spacer(Modifier.height(16.dp))
            LiveWaveform(
                level = maxOf(state.voiceState.inputLevel, state.voiceState.outputLevel),
                isActive = state.voiceState.stage == VoiceEngineStage.LISTENING || state.voiceState.stage == VoiceEngineStage.SPEAKING
            )
            Spacer(Modifier.height(16.dp))

            val liveUser = state.voiceState.partialTranscript.ifBlank { state.voiceState.committedTranscript }
            if (liveUser.isNotBlank()) {
                Text(
                    text = "\"$liveUser\"",
                    style = MaterialTheme.typography.titleMedium,
                    color = JarvisPalette.SoftIce
                )
                Spacer(Modifier.height(8.dp))
            }

            val assistantText = streamingText.ifBlank { state.voiceState.assistantCaption }
            if (assistantText.isNotBlank()) {
                GlassCard {
                    Text(assistantText, style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                Text(
                    text = state.voiceState.statusMessage,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            state.activeTaskPlan?.let { plan ->
                Spacer(Modifier.height(12.dp))
                GlassCard {
                    Text("Live Task Timeline: ${plan.objective}", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    plan.steps.forEach { step ->
                        val color = when (step.status) {
                            PlanStepStatus.COMPLETED -> JarvisPalette.VerifiedEmerald
                            PlanStepStatus.RUNNING -> JarvisPalette.ElectricCyan
                            PlanStepStatus.FAILED -> JarvisPalette.DangerRed
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text("• [${step.status.name}] ${step.title}", color = color, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { if (plan.isPaused) viewModel.resumePlan() else viewModel.pausePlan() }) {
                            Text(if (plan.isPaused) "Resume" else "Pause")
                        }
                        OutlinedButton(onClick = { viewModel.cancelPlan() }) {
                            Text("Cancel Plan")
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = { viewModel.toggleMute() },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(if (state.voiceState.isMuted) JarvisIcons.MicOff else JarvisIcons.Mic, contentDescription = "Mute toggle")
                Spacer(Modifier.width(6.dp))
                Text(if (state.voiceState.isMuted) "Muted" else "Mute")
            }

            Button(
                onClick = { viewModel.interruptOrStop() },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = JarvisPalette.DangerRed, contentColor = Color.White)
            ) {
                Icon(JarvisIcons.Stop, contentDescription = "Interrupt")
                Spacer(Modifier.width(6.dp))
                Text("Interrupt")
            }

            FilledTonalButton(
                onClick = { viewModel.toggleSpeakerphone() },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(JarvisIcons.VolumeOn, contentDescription = "Speaker")
                Spacer(Modifier.width(6.dp))
                Text(if (state.voiceState.isSpeakerphone) "Speaker" else "Headset")
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onSwitchToText,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
        ) {
            Icon(JarvisIcons.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Switch to Text Conversation")
        }
    }
}
