package com.jarvis.feature.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.ai.ClaudeApiClient
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.AiMode
import com.jarvis.core.model.AssistantSettings
import com.jarvis.core.model.ClaudeModelCatalog
import com.jarvis.core.model.ClaudeModelInfo
import com.jarvis.core.model.ElevenLabsVoice
import com.jarvis.core.model.FormalityLevel
import com.jarvis.core.model.JarvisThemeMode
import com.jarvis.core.model.PermissionStatusItem
import com.jarvis.core.model.ResponseLength
import com.jarvis.core.model.SpeechLanguage
import com.jarvis.core.model.WakeWordDiagnosticsReport
import com.jarvis.core.model.WakeWordKeywordMode
import com.jarvis.core.permissions.JarvisPermissionManager
import com.jarvis.core.security.SecureVault
import com.jarvis.core.security.VaultKeys
import com.jarvis.memory.MemoryRepository
import com.jarvis.service.JarvisCoordinator
import com.jarvis.service.JarvisForegroundService
import com.jarvis.voice.ElevenLabsClient
import com.jarvis.wakeword.WakeWordController
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val secureVault: SecureVault,
    private val permissionManager: JarvisPermissionManager,
    private val claudeApiClient: ClaudeApiClient,
    private val elevenLabsClient: ElevenLabsClient,
    private val wakeWordController: WakeWordController,
    private val memoryRepository: MemoryRepository,
    private val coordinator: JarvisCoordinator
) : ViewModel() {

    val settings: StateFlow<AssistantSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AssistantSettings())

    val anthropicConfigured: StateFlow<Boolean> = secureVault.observeConfigured(VaultKeys.ANTHROPIC_API_KEY)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val elevenLabsConfigured: StateFlow<Boolean> = secureVault.observeConfigured(VaultKeys.ELEVENLABS_API_KEY)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val picovoiceConfigured: StateFlow<Boolean> = secureVault.observeConfigured(VaultKeys.PICOVOICE_ACCESS_KEY)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _claudeModels = MutableStateFlow(ClaudeModelCatalog.defaultModels)
    val claudeModels: StateFlow<List<ClaudeModelInfo>> = _claudeModels.asStateFlow()

    private val _elevenVoices = MutableStateFlow<List<ElevenLabsVoice>>(
        listOf(
            ElevenLabsVoice("JBFqnCBsd6RMkjVDRZzb", "George (Warm British)", "premade", "Calm, articulate assistant voice"),
            ElevenLabsVoice("onwK4e9ZLuTAKqWW03F9", "Daniel (Authoritative)", "premade", "Crisp, clear conversational voice"),
            ElevenLabsVoice("EXAVITQu4vr4xnSDxMaL", "Sarah (Warm Clear)", "premade", "Natural multilingual clarity")
        )
    )
    val elevenVoices: StateFlow<List<ElevenLabsVoice>> = _elevenVoices.asStateFlow()

    private val _permissions = MutableStateFlow<List<PermissionStatusItem>>(emptyList())
    val permissions: StateFlow<List<PermissionStatusItem>> = _permissions.asStateFlow()

    private val _diagnostics = MutableStateFlow<WakeWordDiagnosticsReport?>(null)
    val diagnostics: StateFlow<WakeWordDiagnosticsReport?> = _diagnostics.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _backupJson = MutableStateFlow<String?>(null)
    val backupJson: StateFlow<String?> = _backupJson.asStateFlow()

    init {
        refreshPermissionsAndDiagnostics()
    }

    fun clearBanner() { _statusBanner.value = null }
    fun clearBackup() { _backupJson.value = null }

    fun refreshPermissionsAndDiagnostics() {
        viewModelScope.launch {
            _permissions.value = permissionManager.snapshotAll()
            _diagnostics.value = wakeWordController.runDiagnostics()
        }
    }

    fun saveApiKey(vaultKey: String, value: String) {
        viewModelScope.launch {
            secureVault.putSecret(vaultKey, value)
            refreshPermissionsAndDiagnostics()
            _statusBanner.value = "Credential saved securely in Android Keystore."
        }
    }

    fun testAnthropicConnection(overrideKey: String? = null) {
        viewModelScope.launch {
            _statusBanner.value = "Testing Anthropic Claude connection..."
            claudeApiClient.testConnection(overrideKey).fold(
                onSuccess = { models ->
                    _claudeModels.value = models
                    _statusBanner.value = "Anthropic connected! ${models.size} models verified."
                },
                onFailure = { err ->
                    _statusBanner.value = "Anthropic connection failed: ${err.message}"
                }
            )
        }
    }

    fun testElevenLabsConnection(overrideKey: String? = null) {
        viewModelScope.launch {
            _statusBanner.value = "Testing ElevenLabs connection..."
            elevenLabsClient.checkHealth(overrideKey).fold(
                onSuccess = { sub ->
                    elevenLabsClient.fetchVoices(overrideKey).onSuccess { voices ->
                        if (voices.isNotEmpty()) _elevenVoices.value = voices
                    }
                    _statusBanner.value = "ElevenLabs connected (${sub.tier}: ${sub.characterCount}/${sub.characterLimit} chars)."
                },
                onFailure = { err ->
                    _statusBanner.value = "ElevenLabs test failed: ${err.message}"
                }
            )
        }
    }

    fun updateSettings(transform: (AssistantSettings) -> AssistantSettings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
            refreshPermissionsAndDiagnostics()
        }
    }

    fun setTheme(mode: JarvisThemeMode) = updateSettings { it.copy(themeMode = mode) }
    fun setAiMode(mode: AiMode) = updateSettings { it.copy(aiMode = mode, claudeModelId = mode.defaultModelId) }
    fun setClaudeModel(id: String) = updateSettings { it.copy(claudeModelId = id) }
    fun setVoice(v: ElevenLabsVoice) = updateSettings { it.copy(elevenLabsVoiceId = v.voiceId, elevenLabsVoiceName = v.name) }
    fun setLanguage(lang: SpeechLanguage) = updateSettings { it.copy(personality = it.personality.copy(primaryLanguage = lang)) }
    fun setFormality(level: FormalityLevel) = updateSettings { it.copy(personality = it.personality.copy(formality = level)) }
    fun setResponseLength(len: ResponseLength) = updateSettings { it.copy(personality = it.personality.copy(responseLength = len)) }

    fun importCustomWakeWordPpn(uri: Uri) {
        viewModelScope.launch {
            val dest = File(context.filesDir, "hey_jarvis_custom.ppn")
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("Cannot read .ppn file")
                }
            }
            copied.fold(
                onSuccess = {
                    updateSettings {
                        it.copy(
                            customWakeWordPath = dest.absolutePath,
                            wakeWordMode = WakeWordKeywordMode.CUSTOM_PPN_HEY_JARVIS
                        )
                    }
                    _statusBanner.value = "Imported custom .ppn wake-word model."
                },
                onFailure = { _statusBanner.value = "Failed to import .ppn: ${it.message}" }
            )
        }
    }

    fun startOrStopWakeWord(enable: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(wakeWordEnabled = enable) }
            if (enable) JarvisForegroundService.startStandby(context)
            else JarvisForegroundService.stopAll(context)
        }
    }

    fun saveMomAlias(name: String, phone: String) {
        if (phone.isBlank()) return
        viewModelScope.launch {
            memoryRepository.saveAlias("mom", name.ifBlank { "Mom" }, phone)
            _statusBanner.value = "Confirmed alias 'Mom' -> ${name.ifBlank { "Mom" }}."
        }
    }

    fun runFirstCommandTest(prompt: String = "What's my battery percentage?") {
        coordinator.submitTextOrMultimodalTurn(
            conversationId = coordinator.activeConversationId.value,
            userText = prompt,
            isPrivate = false,
            speakReply = true
        )
        _statusBanner.value = "Ran first-command verification: '$prompt'"
    }

    fun openPermissionSettings(key: String) {
        runCatching { context.startActivity(permissionManager.settingsIntentForKey(key)) }
    }

    fun exportBackup() {
        viewModelScope.launch {
            _backupJson.value = settingsRepository.exportSettingsJson()
        }
    }

    fun importBackup(raw: String) {
        viewModelScope.launch {
            val ok = settingsRepository.importSettingsJson(raw)
            _statusBanner.value = if (ok) "Settings backup restored." else "Invalid settings backup JSON."
        }
    }

    fun completeOnboarding() = updateSettings { it.copy(onboardingCompleted = true) }
    fun reopenOnboarding() = updateSettings { it.copy(onboardingCompleted = false) }
}
