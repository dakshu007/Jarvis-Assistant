package com.jarvis.feature.routines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.automation.AutomationRepository
import com.jarvis.core.database.MeetingNoteEntity
import com.jarvis.core.database.ProductivityDao
import com.jarvis.core.model.FocusSessionState
import com.jarvis.core.model.MeetingNote
import com.jarvis.core.model.RoutineActionStep
import com.jarvis.core.model.RoutineDefinition
import com.jarvis.core.model.RoutineRunRecord
import com.jarvis.core.model.RoutineTriggerType
import com.jarvis.voice.VoiceAudioEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@HiltViewModel
class RoutinesViewModel @Inject constructor(
    private val automationRepository: AutomationRepository,
    private val productivityDao: ProductivityDao,
    private val voiceAudioEngine: VoiceAudioEngine,
    private val json: Json
) : ViewModel() {

    val routines: StateFlow<List<RoutineDefinition>> = automationRepository.observeRoutines()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val runs: StateFlow<List<RoutineRunRecord>> = automationRepository.observeRuns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val focusState: StateFlow<FocusSessionState> = automationRepository.focusState

    val meetings: StateFlow<List<MeetingNote>> = productivityDao.observeMeetings()
        .map { list ->
            list.map { e ->
                MeetingNote(
                    id = e.id,
                    title = e.title,
                    consentAcknowledged = e.consentAcknowledged,
                    transcript = e.transcript,
                    summary = e.summary,
                    actionItems = runCatching { json.decodeFromString<List<String>>(e.actionItemsJson) }.getOrDefault(emptyList()),
                    durationSeconds = e.durationSeconds,
                    createdAtMs = e.createdAtMs
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    private val _teachPreview = MutableStateFlow<RoutineDefinition?>(null)
    val teachPreview: StateFlow<RoutineDefinition?> = _teachPreview.asStateFlow()

    private val _meetingTranscript = MutableStateFlow("")
    val meetingTranscript: StateFlow<String> = _meetingTranscript.asStateFlow()

    private val _isRecordingMeeting = MutableStateFlow(false)
    val isRecordingMeeting: StateFlow<Boolean> = _isRecordingMeeting.asStateFlow()

    private val _exportedJson = MutableStateFlow<String?>(null)
    val exportedJson: StateFlow<String?> = _exportedJson.asStateFlow()

    fun clearToast() { _statusToast.value = null }
    fun clearExport() { _exportedJson.value = null }

    fun previewTeachMode(name: String, instruction: String) {
        if (instruction.isBlank()) return
        _teachPreview.value = automationRepository.compileTeachModeRoutine(name, instruction)
    }

    fun saveTeachPreview() {
        val preview = _teachPreview.value ?: return
        viewModelScope.launch {
            automationRepository.saveRoutine(preview)
            _teachPreview.value = null
            _statusToast.value = "Saved routine '${preview.name}'."
        }
    }

    fun createComposerRoutine(
        name: String,
        triggerPhrase: String,
        triggerType: RoutineTriggerType,
        hour: Int?,
        minute: Int?,
        minBattery: Int?,
        requireWifi: Boolean,
        steps: List<RoutineActionStep>
    ) {
        if (name.isBlank() || steps.isEmpty()) return
        viewModelScope.launch {
            val def = RoutineDefinition(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                description = steps.joinToString(" -> ") { it.humanLabel },
                triggerPhrase = triggerPhrase.trim(),
                triggerType = triggerType,
                scheduleHour = hour,
                scheduleMinute = minute,
                conditionBatteryMin = minBattery,
                conditionWifiRequired = requireWifi,
                steps = steps
            )
            automationRepository.saveRoutine(def)
            _statusToast.value = "Created routine '${def.name}'."
        }
    }

    fun toggleRoutine(id: String, enabled: Boolean) {
        viewModelScope.launch { automationRepository.setEnabled(id, enabled) }
    }

    fun runRoutineNow(id: String) {
        viewModelScope.launch {
            val rec = automationRepository.runRoutine(id)
            _statusToast.value = "${rec.routineName}: ${rec.status.name} — ${rec.summary}"
        }
    }

    fun deleteRoutine(id: String) {
        viewModelScope.launch { automationRepository.deleteRoutine(id) }
    }

    fun exportRoutines() {
        viewModelScope.launch {
            _exportedJson.value = automationRepository.exportRoutinesJson()
        }
    }

    fun importRoutines(rawJson: String) {
        viewModelScope.launch {
            automationRepository.importRoutinesJson(rawJson).fold(
                onSuccess = { count -> _statusToast.value = "Imported $count routine(s)." },
                onFailure = { _statusToast.value = "Invalid routine JSON: ${it.message}" }
            )
        }
    }

    fun startFocus(minutes: Int, label: String, enableDnd: Boolean) {
        automationRepository.startFocusSession(minutes, label, enableDnd, null)
        _statusToast.value = "Focus Guardian active ($minutes min)."
    }

    fun stopFocus() = automationRepository.stopFocusSession()

    fun captureMeetingUtterance() {
        viewModelScope.launch {
            _isRecordingMeeting.value = true
            val res = voiceAudioEngine.captureSingleUtterance(onPartial = { p ->
                _meetingTranscript.value = (_meetingTranscript.value + "\n" + p).trim()
            })
            _isRecordingMeeting.value = false
            res.onSuccess { text ->
                if (text.isNotBlank()) {
                    _meetingTranscript.value = if (_meetingTranscript.value.isBlank()) text
                    else "${_meetingTranscript.value}\n$text"
                }
            }
        }
    }

    fun saveMeeting(title: String, consentAcknowledged: Boolean) {
        if (!consentAcknowledged || _meetingTranscript.value.isBlank()) return
        val transcript = _meetingTranscript.value.trim()
        val sentences = transcript.split(Regex("[.!?\\n]+")).map { it.trim() }.filter { it.isNotBlank() }
        val actionItems = sentences.filter {
            it.contains("todo", true) || it.contains("action", true) ||
                it.contains("follow up", true) || it.contains("will ", true) || it.contains("need to", true)
        }.take(6)
        val summary = sentences.take(3).joinToString(". ")
        viewModelScope.launch {
            productivityDao.insertMeeting(
                MeetingNoteEntity(
                    id = UUID.randomUUID().toString(),
                    title = title.ifBlank { "Meeting Note" },
                    consentAcknowledged = true,
                    transcript = transcript,
                    summary = summary.ifBlank { transcript.take(180) },
                    actionItemsJson = json.encodeToString(actionItems),
                    durationSeconds = (transcript.split(" ").size / 2).coerceAtLeast(10),
                    createdAtMs = System.currentTimeMillis()
                )
            )
            _meetingTranscript.value = ""
            _statusToast.value = "Meeting note saved locally."
        }
    }

    fun deleteMeeting(id: String) {
        viewModelScope.launch { productivityDao.deleteMeeting(id) }
    }

    companion object {
        val stepPresets: List<RoutineActionStep> = listOf(
            RoutineActionStep(0, "set_dnd", buildJsonObject { put("enabled", true) }.toString(), "Enable Do Not Disturb"),
            RoutineActionStep(0, "set_timer", buildJsonObject { put("seconds", 1500); put("label", "Routine Timer") }.toString(), "25m Timer"),
            RoutineActionStep(0, "toggle_flashlight", buildJsonObject { put("enabled", true) }.toString(), "Turn On Flashlight"),
            RoutineActionStep(0, "get_device_status", "{}", "Check Device Status"),
            RoutineActionStep(0, "read_notifications", "{}", "Summarize Notifications"),
            RoutineActionStep(0, "start_focus_session", buildJsonObject { put("minutes", 50); put("label", "Deep Focus") }.toString(), "Start 50m Focus")
        )
    }
}
