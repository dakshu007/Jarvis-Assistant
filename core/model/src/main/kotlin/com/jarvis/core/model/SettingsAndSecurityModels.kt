package com.jarvis.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class JarvisThemeMode(val label: String) {
    OLED_DARK("OLED Deep Black"),
    MIDNIGHT_NAVY("Midnight Navy"),
    LIGHT("Daylight Clean"),
    MATERIAL_YOU("Material You Dynamic")
}

@Serializable
enum class FormalityLevel(val label: String) {
    CLASSIC_BUTLER("Classic Formal (\"sir\")"),
    PROFESSIONAL("Crisp Professional"),
    WARM_COMPANION("Warm & Conversational")
}

@Serializable
enum class ResponseLength(val label: String) {
    CONCISE("Concise"),
    BALANCED("Balanced"),
    DETAILED("Detailed")
}

@Serializable
data class PersonalityConfig(
    val assistantName: String = "JARVIS",
    val formOfAddress: String = "sir",
    val formality: FormalityLevel = FormalityLevel.CLASSIC_BUTLER,
    val humorLevel: Float = 0.25f,
    val responseLength: ResponseLength = ResponseLength.CONCISE,
    val primaryLanguage: SpeechLanguage = SpeechLanguage.ENGLISH,
    val customInstructions: String = ""
)

@Serializable
data class AssistantSettings(
    val onboardingCompleted: Boolean = false,
    val themeMode: JarvisThemeMode = JarvisThemeMode.OLED_DARK,
    val reducedMotion: Boolean = false,
    val privacyMode: Boolean = false,
    val offlineMode: Boolean = false,
    val memoryEnabled: Boolean = true,
    val predictiveSuggestionsEnabled: Boolean = true,
    val dailyBriefingEnabled: Boolean = true,
    val morningBriefingHour: Int = 8,
    val eveningBriefingHour: Int = 20,
    val aiMode: AiMode = AiMode.AUTOMATIC,
    val claudeModelId: String = ClaudeModelCatalog.SONNET_5_5,
    val elevenLabsVoiceId: String = "JBFqnCBsd6RMkjVDRZzb",
    val elevenLabsVoiceName: String = "George (Licensed Studio Voice)",
    val elevenLabsTtsModel: String = "eleven_flash_v2_5",
    val elevenLabsSttModel: String = "scribe_v3_live",
    val voiceSpeed: Float = 1.0f,
    val wakeWordEnabled: Boolean = false,
    val wakeWordMode: WakeWordKeywordMode = WakeWordKeywordMode.BUILTIN_JARVIS,
    val wakeWordSensitivity: Float = 0.65f,
    val customWakeWordPath: String = "",
    val floatingBubbleEnabled: Boolean = false,
    val accessibilityAutomationEnabled: Boolean = false,
    val biometricForSensitiveActions: Boolean = true,
    val dailyTokenBudget: Long = 250_000L,
    val dailyVoiceCharBudget: Long = 50_000L,
    val weatherCity: String = "Bengaluru",
    val weatherLat: Double = 12.9716,
    val weatherLon: Double = 77.5946,
    val emergencyContactName: String = "",
    val emergencyContactNumber: String = "",
    val personality: PersonalityConfig = PersonalityConfig(),
    val notificationAllowlistPackages: Set<String> = emptySet()
)

@Serializable
data class AuditLogEntry(
    val id: String,
    val toolId: String,
    val actionTitle: String,
    val status: ActionStatus,
    val riskLevel: RiskLevel,
    val permissionsUsed: List<String>,
    val summary: String,
    val verificationNote: String,
    val replayArgumentsJson: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class ApiUsageEntry(
    val id: String,
    val provider: String,
    val model: String,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val voiceChars: Long = 0L,
    val sttSeconds: Long = 0L,
    val estimatedCostUsd: Double = 0.0,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class PermissionStatusItem(
    val key: String,
    val title: String,
    val description: String,
    val granted: Boolean,
    val requiredForCore: Boolean,
    val fallbackNote: String
)

@Serializable
enum class IntegrationProvider(
    val displayName: String,
    val category: String,
    val authType: String,
    val docsHint: String
) {
    GOOGLE_CALENDAR("Google Calendar", "Productivity", "OAuth 2.0 Bearer", "Reads & creates calendar events via Google Calendar v3"),
    GMAIL("Gmail", "Messaging", "OAuth 2.0 Bearer", "Drafts & summarizes emails via Gmail REST API"),
    GOOGLE_DRIVE("Google Drive", "Files", "OAuth 2.0 Bearer", "Searches & imports authorized Drive docs"),
    GOOGLE_MAPS("Google Maps / Places", "Navigation", "API Key + Intent", "Places search & turn-by-turn deep links"),
    SPOTIFY("Spotify", "Media", "OAuth 2.0 + App Link", "Playback search & Spotify Web API"),
    YOUTUBE("YouTube Data", "Media", "API Key + App Link", "Searches videos & opens playback"),
    NOTION("Notion", "Knowledge", "Internal Integration Token", "Queries & appends Notion pages/databases"),
    TODOIST("Todoist", "Productivity", "API Bearer Token", "Syncs & adds Todoist tasks"),
    HOME_ASSISTANT("Home Assistant", "Smart Home", "Base URL + Long-Lived Token", "Triggers HA scenes, lights, switches"),
    CUSTOM_WEBHOOK("Custom Webhook", "Automation", "HTTPS URL + HMAC/Header", "Sends signed JSON triggers to user endpoints")
}

@Serializable
data class IntegrationStatus(
    val provider: IntegrationProvider,
    val connected: Boolean = false,
    val endpointOrAccount: String = "",
    val lastTestedAtMs: Long? = null,
    val lastTestOk: Boolean? = null,
    val lastMessage: String = "Not configured"
)

@Serializable
data class SecurityAlert(
    val id: String,
    val severity: String,
    val title: String,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class ContextSnapshot(
    val localTimeFormatted: String,
    val localDateFormatted: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val isPowerSaveMode: Boolean,
    val networkStatus: String,
    val bluetoothConnectedNames: List<String>,
    val activeMediaTitle: String?,
    val nextCalendarEvent: String?,
    val weatherSummary: String?,
    val recentCommands: List<String>
)
