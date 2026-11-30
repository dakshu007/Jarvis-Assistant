package com.jarvis.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Deterministic risk classification defined by Security Section 17.
 * Wake-word detection or voice identity alone is never authentication.
 */
@Serializable
enum class RiskLevel(val tier: Int, val label: String) {
    /** Level 1: low-risk local actions (open app, time, battery, flashlight, volume). */
    LOW(1, "Low Risk (Local)"),

    /** Level 2: personal actions (contacts, notifications, calendar create, requested calls). */
    PERSONAL(2, "Personal Action"),

    /** Level 3: sensitive actions (send SMS/email, share files/location, delete, key settings). */
    SENSITIVE(3, "Sensitive (Confirmation Required)"),

    /** Level 4: financial, purchases, account security, OTP/password/auth screens. */
    CRITICAL_RESTRICTED(4, "Restricted (Manual User Action)")
}

@Serializable
enum class ConfirmationPolicy {
    NONE,
    CONTEXTUAL_OR_FIRST_TIME,
    EXPLICIT_USER_CONFIRMATION,
    BIOMETRIC_AND_EXPLICIT,
    HANDOFF_TO_USER_ONLY
}

@Serializable
enum class ActionStatus {
    INITIATED,
    COMPLETED,
    FAILED,
    UNVERIFIED,
    CANCELLED,
    NEEDS_USER_ACTION,
    NEEDS_CONFIRMATION
}

@Serializable
enum class ToolDomain(val displayName: String) {
    PHONE_CONTACTS("Phone & Contacts"),
    MESSAGING("Messaging"),
    APPS("Apps & Navigation"),
    SETTINGS("Settings & Hardware"),
    PRODUCTIVITY("Productivity"),
    MEDIA("Media"),
    NAVIGATION("Navigation"),
    FILES("Files & Knowledge"),
    CAMERA_VISION("Camera & Vision"),
    MEMORY("Memory"),
    AUTOMATION("Automation")
}

@Serializable
data class ToolParameterSpec(
    val name: String,
    val type: String,
    val description: String,
    val required: Boolean = false,
    val enumValues: List<String> = emptyList()
)

@Serializable
data class ToolContract(
    val id: String,
    val domain: ToolDomain,
    val description: String,
    val parameters: List<ToolParameterSpec>,
    val requiredPermissions: List<String> = emptyList(),
    val minApiLevel: Int = 29,
    val riskLevel: RiskLevel,
    val confirmationPolicy: ConfirmationPolicy,
    val timeoutMs: Long = 10_000L,
    val supportsOffline: Boolean = false,
    val reversible: Boolean = false,
    val idempotent: Boolean = false
)

@Serializable
data class ToolExecutionRequest(
    val callId: String,
    val toolId: String,
    val arguments: JsonObject,
    val authorizationToken: String? = null,
    val userConfirmed: Boolean = false,
    val biometricVerified: Boolean = false,
    val sourcePrompt: String = ""
)

@Serializable
data class ToolExecutionResult(
    val callId: String,
    val toolId: String,
    val status: ActionStatus,
    val summary: String,
    val structuredData: Map<String, String> = emptyMap(),
    val verificationNote: String = "",
    val errorCode: String? = null,
    val missingPermissions: List<String> = emptyList(),
    val manualFallbackHint: String? = null,
    val riskLevel: RiskLevel = RiskLevel.LOW,
    val durationMs: Long = 0L,
    val undoHint: String? = null
)
