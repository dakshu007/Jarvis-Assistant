package com.jarvis.feature.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.ai.DailyBriefingResult
import com.jarvis.ai.DailyIntelligenceEngine
import com.jarvis.ai.PredictiveSuggestion
import com.jarvis.automation.AutomationRepository
import com.jarvis.automation.ContextEngine
import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.database.ProductivityDao
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.ActionStatus
import com.jarvis.core.model.AssistantSettings
import com.jarvis.core.model.AuditLogEntry
import com.jarvis.core.model.ContextSnapshot
import com.jarvis.core.model.RiskLevel
import com.jarvis.core.model.TaskPlan
import com.jarvis.core.model.VoicePlaybackState
import com.jarvis.core.model.WakeWordStatus
import com.jarvis.service.JarvisCoordinator
import com.jarvis.service.JarvisFloatingBubbleService
import com.jarvis.service.JarvisForegroundService
import com.jarvis.voice.VoiceAudioEngine
import com.jarvis.wakeword.WakeWordController
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeDashboardState(
    val settings: AssistantSettings = AssistantSettings(),
    val voiceState: VoicePlaybackState = VoicePlaybackState(),
    val wakeStatus: WakeWordStatus = WakeWordStatus(),
    val contextSnapshot: ContextSnapshot? = null,
    val briefing: DailyBriefingResult? = null,
    val suggestions: List<PredictiveSuggestion> = emptyList(),
    val recentAudit: List<AuditLogEntry> = emptyList(),
    val activeTaskPlan: TaskPlan? = null,
    val isBusy: Boolean = false
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val voiceAudioEngine: VoiceAudioEngine,
    private val wakeWordController: WakeWordController,
    private val contextEngine: ContextEngine,
    private val dailyIntelligenceEngine: DailyIntelligenceEngine,
    private val automationRepository: AutomationRepository,
    private val auditAndUsageDao: AuditAndUsageDao,
    private val productivityDao: ProductivityDao,
    private val coordinator: JarvisCoordinator
) : ViewModel() {

    private val _contextSnapshot = MutableStateFlow<ContextSnapshot?>(null)
    private val _briefing = MutableStateFlow<DailyBriefingResult?>(null)
    private val _suggestions = MutableStateFlow<List<PredictiveSuggestion>>(emptyList())

    val state: StateFlow<HomeDashboardState> = combine(
        settingsRepository.settings,
        voiceAudioEngine.state,
        wakeWordController.status,
        auditAndUsageDao.observeAuditLogs(),
        automationRepository.activeTaskPlan,
        coordinator.isBusy,
        _contextSnapshot,
        _briefing,
        _suggestions
    ) { values ->
        val settings = values[0] as AssistantSettings
        val voice = values[1] as VoicePlaybackState
        val wake = values[2] as WakeWordStatus
        @Suppress("UNCHECKED_CAST")
        val audits = (values[3] as List<com.jarvis.core.database.AuditLogEntity>).take(5).map {
            AuditLogEntry(
                id = it.id,
                toolId = it.toolId,
                actionTitle = it.actionTitle,
                status = runCatching { ActionStatus.valueOf(it.status) }.getOrDefault(ActionStatus.UNVERIFIED),
                riskLevel = runCatching { RiskLevel.valueOf(it.riskLevel) }.getOrDefault(RiskLevel.LOW),
                permissionsUsed = emptyList(),
                summary = it.summary,
                verificationNote = it.verificationNote,
                timestampMs = it.timestampMs
            )
        }
        val plan = values[4] as TaskPlan?
        val busy = values[5] as Boolean
        val snap = values[6] as ContextSnapshot?
        val brief = values[7] as DailyBriefingResult?
        @Suppress("UNCHECKED_CAST")
        val sug = values[8] as List<PredictiveSuggestion>

        HomeDashboardState(
            settings = settings,
            voiceState = voice,
            wakeStatus = wake,
            contextSnapshot = snap,
            briefing = brief,
            suggestions = sug,
            recentAudit = audits,
            activeTaskPlan = plan,
            isBusy = busy
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeDashboardState())

    val streamingText: StateFlow<String> = coordinator.streamingAssistantText

    init {
        refreshDashboard()
    }

    fun refreshDashboard() {
        viewModelScope.launch {
            val s = settingsRepository.current()
            val snap = contextEngine.capture(includeWeatherFetch = true)
            _contextSnapshot.value = snap
            val brief = dailyIntelligenceEngine.buildBriefing(s, snap)
            _briefing.value = brief
            _suggestions.value = dailyIntelligenceEngine.suggestActions(
                s, snap, brief.openTasksCount, brief.unreadDigestCount
            )
        }
    }

    fun onOrbTap() {
        val currentStage = voiceAudioEngine.state.value.stage
        if (currentStage == com.jarvis.core.model.VoiceEngineStage.SPEAKING ||
            currentStage == com.jarvis.core.model.VoiceEngineStage.LISTENING
        ) {
            coordinator.stopCurrentTurn()
        } else {
            coordinator.triggerInteractiveVoiceTurn(speakGreeting = false)
        }
    }

    fun runQuickPrompt(prompt: String, speakReply: Boolean = true) {
        coordinator.submitTextOrMultimodalTurn(
            conversationId = coordinator.activeConversationId.value,
            userText = prompt,
            isPrivate = false,
            speakReply = speakReply
        )
    }

    fun speakDailyBriefing() {
        val text = _briefing.value?.summaryText ?: return
        viewModelScope.launch { voiceAudioEngine.speak(text) }
    }

    fun toggleWakeWordStandby() {
        viewModelScope.launch {
            val currentlyActive = wakeWordController.status.value.active
            if (currentlyActive) {
                JarvisForegroundService.stopAll(context)
                settingsRepository.update { it.copy(wakeWordEnabled = false) }
            } else {
                settingsRepository.update { it.copy(wakeWordEnabled = true) }
                JarvisForegroundService.startStandby(context)
            }
        }
    }

    fun toggleFloatingBubble() {
        viewModelScope.launch {
            val next = !settingsRepository.current().floatingBubbleEnabled
            settingsRepository.update { it.copy(floatingBubbleEnabled = next) }
            val intent = android.content.Intent(context, JarvisFloatingBubbleService::class.java)
            if (next) runCatching { context.startService(intent) } else context.stopService(intent)
        }
    }

    fun toggleMute() = voiceAudioEngine.toggleMute()
    fun toggleSpeakerphone() = voiceAudioEngine.setSpeakerphone(!voiceAudioEngine.state.value.isSpeakerphone)
    fun interruptOrStop() = coordinator.stopCurrentTurn()
    fun pausePlan() = automationRepository.pauseActivePlan()
    fun resumePlan() = automationRepository.resumeActivePlan()
    fun cancelPlan() = automationRepository.cancelActivePlan()
}
