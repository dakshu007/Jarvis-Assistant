package com.jarvis.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class FeatureStatus(val badge: String) {
    IMPLEMENTED_AND_VERIFIED("Implemented & Verified"),
    IMPLEMENTED_NEEDS_DEVICE_TEST("Implemented (Needs Physical Device Test)"),
    REQUIRES_USER_CONFIG("Requires User Credentials / Role"),
    ANDROID_RESTRICTED("Android Policy Restricted (Fallback Active)"),
    NOT_IMPLEMENTED("Not Implemented")
}

@Serializable
data class FeatureMatrixItem(
    val area: String,
    val capability: String,
    val status: FeatureStatus,
    val notes: String
)

object JarvisFeatureMatrix {
    val entries: List<FeatureMatrixItem> = listOf(
        FeatureMatrixItem("AI Brain", "Anthropic Claude Messages API (SSE streaming, tool_use, adaptive thinking)", FeatureStatus.REQUIRES_USER_CONFIG, "Works once Anthropic API key is entered in Onboarding/Settings."),
        FeatureMatrixItem("AI Modes", "Fast (Haiku 5.5), Smart (Sonnet 5.5), Deep Thinking (Opus 5.5), Automatic local+cloud router", FeatureStatus.IMPLEMENTED_AND_VERIFIED, "Local router executes offline commands directly; cloud tiers scale automatically."),
        FeatureMatrixItem("Voice TTS/STT", "ElevenLabs WebSocket TTS (eleven_flash_v2_5) & Realtime STT (scribe_v3_live)", FeatureStatus.REQUIRES_USER_CONFIG, "Automatic fallback to Android TextToSpeech and SpeechRecognizer when unconfigured or offline."),
        FeatureMatrixItem("Offline Voice", "Android TextToSpeech + SpeechRecognizer + Local Command Engine", FeatureStatus.IMPLEMENTED_NEEDS_DEVICE_TEST, "Executes time, battery, flashlight, volume, alarms, timers, apps, notes without cloud."),
        FeatureMatrixItem("Wake Word", "Picovoice Porcupine on-device ('Jarvis' built-in + custom .ppn)", FeatureStatus.REQUIRES_USER_CONFIG, "Requires Picovoice AccessKey; manual triggers (Tile, Widget, Bubble, Tap) work immediately."),
        FeatureMatrixItem("Lock Screen & Screen-off", "VoiceInteractionService, Foreground Microphone Service & Biometric gate", FeatureStatus.IMPLEMENTED_NEEDS_DEVICE_TEST, "Android/OEM background mic & lock screen rules vary; never bypasses secure lock screens."),
        FeatureMatrixItem("Phone & Contacts", "Contact search, Mom/custom aliases, duplicate clarification, CALL/DIAL", FeatureStatus.IMPLEMENTED_NEEDS_DEVICE_TEST, "Distinguishes dialing/initiation vs live connected call state; requires runtime permissions."),
        FeatureMatrixItem("Messaging", "Confirmed SMS via SmsManager / SENDTO fallback, WhatsApp/Telegram/Email drafts, Notification reply", FeatureStatus.IMPLEMENTED_NEEDS_DEVICE_TEST, "Risk Level 3 confirmation mandatory before sending SMS."),
        FeatureMatrixItem("Apps & Settings", "App launcher, Torch, Volume, DND, Official Wi-Fi/BT/Data Settings Panels", FeatureStatus.IMPLEMENTED_NEEDS_DEVICE_TEST, "Uses official Settings Panels where Android prohibits silent direct toggles."),
        FeatureMatrixItem("Vision & Screen", "On-device ML Kit OCR/QR, Camera capture, MediaProjection screen analysis, Claude Vision", FeatureStatus.IMPLEMENTED_NEEDS_DEVICE_TEST, "MediaProjection requires explicit per-session capture consent and respects FLAG_SECURE."),
        FeatureMatrixItem("Memory & Vault", "Room-backed facts, aliases, habits, TF-IDF semantic search, SAF document vault", FeatureStatus.IMPLEMENTED_AND_VERIFIED, "Secrets/OTPs/cards blocked from retention; supports export and full purge."),
        FeatureMatrixItem("Automation", "Automation Studio, Teach Mode, Command Composer, WorkManager schedules, Focus Guardian, Action Replay", FeatureStatus.IMPLEMENTED_AND_VERIFIED, "Sensitive steps re-prompt for authorization during Action Replay."),
        FeatureMatrixItem("Accessibility", "Optional JarvisAccessibilityService bounded UI automation", FeatureStatus.ANDROID_RESTRICTED, "Off by default; blocks password/OTP/permission/financial screens; shows live cancel pill."),
        FeatureMatrixItem("Security", "Android Keystore AES-GCM vault, BiometricPrompt, Prompt-Injection defense, Audit logs", FeatureStatus.IMPLEMENTED_AND_VERIFIED, "No secrets hardcoded in APK or repository.")
    )
}
