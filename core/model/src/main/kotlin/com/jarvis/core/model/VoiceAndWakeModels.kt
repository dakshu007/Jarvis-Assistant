package com.jarvis.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class SpeechLanguage(
    val code: String,
    val displayName: String,
    val nativeLabel: String,
    val isCodeMixed: Boolean = false
) {
    ENGLISH("en", "English", "English"),
    TAMIL("ta", "Tamil", "தமிழ்"),
    HINDI("hi", "Hindi", "हिन्दी"),
    TELUGU("te", "Telugu", "తెలుగు"),
    MALAYALAM("ml", "Malayalam", "മലയാളം"),
    KANNADA("kn", "Kannada", "ಕನ್ನಡ"),
    HINGLISH("hi-en", "Hinglish", "Hinglish", isCodeMixed = true),
    TANGLISH("ta-en", "Tanglish", "Tanglish", isCodeMixed = true)
}

@Serializable
enum class VoiceEngineStage {
    IDLE,
    WAKE_STANDBY,
    LISTENING,
    TRANSCRIBING,
    THINKING,
    EXECUTING_TOOLS,
    SPEAKING,
    AWAITING_CONFIRMATION,
    ERROR
}

@Serializable
enum class SttProvider {
    ELEVENLABS_REALTIME,
    ELEVENLABS_BATCH,
    ANDROID_ON_DEVICE,
    ANDROID_SPEECH_RECOGNIZER
}

@Serializable
enum class TtsProvider {
    ELEVENLABS_WEBSOCKET,
    ELEVENLABS_STREAM,
    ANDROID_TTS
}

@Serializable
data class ElevenLabsVoice(
    val voiceId: String,
    val name: String,
    val category: String = "premade",
    val description: String = "",
    val previewUrl: String? = null,
    val labels: Map<String, String> = emptyMap()
)

@Serializable
data class VoicePlaybackState(
    val stage: VoiceEngineStage = VoiceEngineStage.IDLE,
    val partialTranscript: String = "",
    val committedTranscript: String = "",
    val assistantCaption: String = "",
    val inputLevel: Float = 0f,
    val outputLevel: Float = 0f,
    val isMuted: Boolean = false,
    val isSpeakerphone: Boolean = true,
    val isBluetoothConnected: Boolean = false,
    val activeSttProvider: SttProvider = SttProvider.ANDROID_ON_DEVICE,
    val activeTtsProvider: TtsProvider = TtsProvider.ANDROID_TTS,
    val statusMessage: String = "Standing by"
)

@Serializable
enum class WakeWordKeywordMode(val displayName: String) {
    BUILTIN_JARVIS("Jarvis (Porcupine Built-in)"),
    CUSTOM_PPN_HEY_JARVIS("Hey Jarvis (.ppn Custom File)"),
    ANDROID_SPEECH_FALLBACK("On-Device Speech Trigger Fallback"),
    MANUAL_ONLY("Manual Triggers Only (Tile / Widget / Tap)")
}

@Serializable
data class WakeWordStatus(
    val active: Boolean = false,
    val mode: WakeWordKeywordMode = WakeWordKeywordMode.MANUAL_ONLY,
    val sensitivity: Float = 0.65f,
    val lastTriggerEpochMs: Long = 0L,
    val falseTriggerCooldownMs: Long = 2_500L,
    val screenOffWarning: String = "",
    val bluetoothMicAvailable: Boolean = false,
    val foregroundServiceRunning: Boolean = false,
    val diagnosticSummary: String = "Not started"
)

@Serializable
data class WakeWordDiagnosticsReport(
    val manufacturer: String,
    val model: String,
    val androidVersion: Int,
    val hasMicPermission: Boolean,
    val hasNotificationPermission: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val isPowerSaveMode: Boolean,
    val isDefaultAssistant: Boolean,
    val porcupineKeyConfigured: Boolean,
    val customPpnConfigured: Boolean,
    val screenOffRiskNote: String,
    val oemGuidance: String
)
