package com.jarvis.feature.integrations

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.ActionStatus
import com.jarvis.core.model.ApiUsageEntry
import com.jarvis.core.model.AssistantSettings
import com.jarvis.core.model.AuditLogEntry
import com.jarvis.core.model.IntegrationProvider
import com.jarvis.core.model.IntegrationStatus
import com.jarvis.core.model.PermissionStatusItem
import com.jarvis.core.model.RiskLevel
import com.jarvis.core.model.SecurityAlert
import com.jarvis.core.model.ToolExecutionRequest
import com.jarvis.core.permissions.JarvisPermissionManager
import com.jarvis.core.security.SecureVault
import com.jarvis.core.security.VaultKeys
import com.jarvis.device.DeviceToolExecutor
import com.jarvis.service.JarvisCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

@HiltViewModel
class IntegrationsAndSecurityViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secureVault: SecureVault,
    private val settingsRepository: SettingsRepository,
    private val auditAndUsageDao: AuditAndUsageDao,
    private val permissionManager: JarvisPermissionManager,
    private val deviceToolExecutor: DeviceToolExecutor,
    private val coordinator: JarvisCoordinator,
    private val okHttpClient: OkHttpClient,
    private val json: Json
) : ViewModel() {

    val settings: StateFlow<AssistantSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AssistantSettings())

    val auditLogs: StateFlow<List<AuditLogEntry>> = auditAndUsageDao.observeAuditLogs()
        .map { list ->
            list.map { e ->
                AuditLogEntry(
                    id = e.id,
                    toolId = e.toolId,
                    actionTitle = e.actionTitle,
                    status = runCatching { ActionStatus.valueOf(e.status) }.getOrDefault(ActionStatus.UNVERIFIED),
                    riskLevel = runCatching { RiskLevel.valueOf(e.riskLevel) }.getOrDefault(RiskLevel.LOW),
                    permissionsUsed = runCatching { json.decodeFromString<List<String>>(e.permissionsUsedJson) }.getOrDefault(emptyList()),
                    summary = e.summary,
                    verificationNote = e.verificationNote,
                    replayArgumentsJson = e.replayArgumentsJson,
                    timestampMs = e.timestampMs
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val usageLogs: StateFlow<List<ApiUsageEntry>> = auditAndUsageDao.observeUsage()
        .map { list ->
            list.map {
                ApiUsageEntry(it.id, it.provider, it.model, it.inputTokens, it.outputTokens, it.voiceChars, it.sttSeconds, it.estimatedCostUsd, it.timestampMs)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _integrations = MutableStateFlow<List<IntegrationStatus>>(emptyList())
    val integrations: StateFlow<List<IntegrationStatus>> = _integrations.asStateFlow()

    private val _permissions = MutableStateFlow<List<PermissionStatusItem>>(emptyList())
    val permissions: StateFlow<List<PermissionStatusItem>> = _permissions.asStateFlow()

    private val _alerts = MutableStateFlow<List<SecurityAlert>>(emptyList())
    val alerts: StateFlow<List<SecurityAlert>> = _alerts.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    init {
        refresh()
    }

    fun clearFeedback() { _feedback.value = null }

    fun refresh() {
        viewModelScope.launch {
            _permissions.value = permissionManager.snapshotAll()
            val list = IntegrationProvider.entries.map { provider ->
                val secretKey = vaultKeyFor(provider)
                val configured = !secureVault.getSecret(secretKey).isNullOrBlank()
                IntegrationStatus(
                    provider = provider,
                    connected = configured,
                    lastMessage = if (configured) "Credential stored in Android Keystore" else "Not configured"
                )
            }
            _integrations.value = list

            val s = settingsRepository.current()
            val secAlerts = mutableListOf<SecurityAlert>()
            if (!s.biometricForSensitiveActions) {
                secAlerts += SecurityAlert("bio_off", "MEDIUM", "Biometric Gate Disabled", "Enable biometric verification for Risk Level 3 actions in Settings.")
            }
            if (permissionManager.isAccessibilityServiceEnabled()) {
                secAlerts += SecurityAlert("acc_on", "INFO", "Accessibility Interaction Enabled", "Bounded UI automation is active; financial/OTP screens remain blocked.")
            }
            if (s.privacyMode) {
                secAlerts += SecurityAlert("priv_on", "OK", "Privacy Mode Active", "Cloud AI, ElevenLabs, and persistent memory writes are disabled.")
            }
            _alerts.value = secAlerts
        }
    }

    fun saveIntegrationCredential(provider: IntegrationProvider, secretValue: String, endpointValue: String = "") {
        viewModelScope.launch {
            secureVault.putSecret(vaultKeyFor(provider), secretValue)
            if (provider == IntegrationProvider.HOME_ASSISTANT && endpointValue.isNotBlank()) {
                secureVault.putSecret(VaultKeys.HOME_ASSISTANT_URL, endpointValue)
            }
            if (provider == IntegrationProvider.CUSTOM_WEBHOOK && endpointValue.isNotBlank()) {
                secureVault.putSecret(VaultKeys.CUSTOM_WEBHOOK_URL, endpointValue)
            }
            refresh()
            _feedback.value = "${provider.displayName} credential saved in Keystore."
        }
    }

    fun testIntegration(provider: IntegrationProvider) {
        viewModelScope.launch {
            val token = secureVault.getSecret(vaultKeyFor(provider))
            if (token.isNullOrBlank()) {
                _feedback.value = "${provider.displayName}: add an API token / OAuth token first."
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val req = when (provider) {
                        IntegrationProvider.NOTION -> Request.Builder()
                            .url("https://api.notion.com/v1/users/me")
                            .header("Authorization", "Bearer $token")
                            .header("Notion-Version", "2022-06-28")
                            .get().build()
                        IntegrationProvider.TODOIST -> Request.Builder()
                            .url("https://api.todoist.com/rest/v2/projects")
                            .header("Authorization", "Bearer $token")
                            .get().build()
                        IntegrationProvider.HOME_ASSISTANT -> {
                            val baseUrl = secureVault.getSecret(VaultKeys.HOME_ASSISTANT_URL)?.trimEnd('/')
                                ?: error("Home Assistant Base URL missing")
                            Request.Builder()
                                .url("$baseUrl/api/")
                                .header("Authorization", "Bearer $token")
                                .get().build()
                        }
                        IntegrationProvider.SPOTIFY -> Request.Builder()
                            .url("https://api.spotify.com/v1/me")
                            .header("Authorization", "Bearer $token")
                            .get().build()
                        else -> Request.Builder()
                            .url("https://www.googleapis.com/oauth2/v1/tokeninfo?access_token=$token")
                            .get().build()
                    }
                    okHttpClient.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) error("HTTP ${res.code}")
                        "Connected (HTTP ${res.code})"
                    }
                }
            }
            val msg = result.fold(
                onSuccess = { "${provider.displayName} test passed: $it" },
                onFailure = { "${provider.displayName} test failed: ${it.message}" }
            )
            _integrations.value = _integrations.value.map {
                if (it.provider == provider) {
                    it.copy(lastTestedAtMs = System.currentTimeMillis(), lastTestOk = result.isSuccess, lastMessage = msg)
                } else it
            }
            _feedback.value = msg
        }
    }

    fun disconnectIntegration(provider: IntegrationProvider) {
        viewModelScope.launch {
            secureVault.removeSecret(vaultKeyFor(provider))
            refresh()
            _feedback.value = "${provider.displayName} credential revoked."
        }
    }

    fun replayAuditEntry(entry: AuditLogEntry) {
        viewModelScope.launch {
            val args = entry.replayArgumentsJson?.let {
                runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull()
            } ?: JsonObject(emptyMap())
            val res = deviceToolExecutor.execute(
                ToolExecutionRequest(
                    callId = UUID.randomUUID().toString(),
                    toolId = entry.toolId,
                    arguments = args,
                    userConfirmed = entry.riskLevel == RiskLevel.LOW || entry.riskLevel == RiskLevel.PERSONAL,
                    sourcePrompt = "Action Replay"
                )
            )
            _feedback.value = "Replay ${entry.toolId}: ${res.status.name} — ${res.summary}"
        }
    }

    fun emergencyStopAll() {
        coordinator.stopCurrentTurn()
        _feedback.value = "Emergency Stop executed: speech, mic, and active tasks halted."
    }

    fun saveEmergencyContact(name: String, number: String) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(emergencyContactName = name.trim(), emergencyContactNumber = number.trim()) }
            _feedback.value = "Saved emergency shortcut contact."
        }
    }

    fun launchEmergencyDialer() {
        val number = settings.value.emergencyContactNumber
        val uri = if (number.isNotBlank()) Uri.parse("tel:${Uri.encode(number)}") else Uri.parse("tel:")
        context.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun clearAuditLogs() {
        viewModelScope.launch { auditAndUsageDao.clearAuditLogs() }
    }

    private fun vaultKeyFor(provider: IntegrationProvider): String = when (provider) {
        IntegrationProvider.GOOGLE_CALENDAR -> VaultKeys.GOOGLE_CALENDAR_TOKEN
        IntegrationProvider.GMAIL -> VaultKeys.GMAIL_TOKEN
        IntegrationProvider.GOOGLE_DRIVE -> VaultKeys.GOOGLE_DRIVE_TOKEN
        IntegrationProvider.GOOGLE_MAPS -> VaultKeys.GOOGLE_MAPS_KEY
        IntegrationProvider.SPOTIFY -> VaultKeys.SPOTIFY_TOKEN
        IntegrationProvider.YOUTUBE -> VaultKeys.YOUTUBE_API_KEY
        IntegrationProvider.NOTION -> VaultKeys.NOTION_TOKEN
        IntegrationProvider.TODOIST -> VaultKeys.TODOIST_TOKEN
        IntegrationProvider.HOME_ASSISTANT -> VaultKeys.HOME_ASSISTANT_TOKEN
        IntegrationProvider.CUSTOM_WEBHOOK -> VaultKeys.CUSTOM_WEBHOOK_SECRET
    }
}
