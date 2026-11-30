package com.jarvis.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class MemoryCategory(val label: String) {
    PREFERENCE("Preferences"),
    PERSON("Important People"),
    FACT("Personal Facts"),
    HABIT("Habits & Schedule"),
    INSTRUCTION("Custom Instructions"),
    COMMAND("Saved Commands")
}

@Serializable
data class MemoryFact(
    val id: String,
    val category: MemoryCategory,
    val key: String,
    val value: String,
    val confidence: Float = 1.0f,
    val source: String = "user",
    val expiresAtMs: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class ContactAlias(
    val alias: String,
    val displayName: String,
    val phoneNumber: String,
    val contactLookupKey: String? = null,
    val confirmedByUser: Boolean = true,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class KnowledgeDocument(
    val id: String,
    val title: String,
    val sourceUri: String,
    val mimeType: String,
    val chunkCount: Int,
    val charCount: Int,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class KnowledgeSearchResult(
    val docId: String,
    val docTitle: String,
    val snippet: String,
    val score: Double
)

@Serializable
enum class RoutineTriggerType(val label: String) {
    MANUAL_OR_VOICE("Voice / Manual"),
    SCHEDULED_DAILY("Daily Schedule"),
    BATTERY_LOW("Low Battery"),
    BLUETOOTH_CONNECTED("Bluetooth Connected"),
    FOCUS_START("Focus Session")
}

@Serializable
data class RoutineActionStep(
    val order: Int,
    val toolId: String,
    val argumentsJson: String,
    val humanLabel: String,
    val continueOnFailure: Boolean = false
)

@Serializable
data class RoutineDefinition(
    val id: String,
    val name: String,
    val description: String,
    val triggerPhrase: String = "",
    val triggerType: RoutineTriggerType = RoutineTriggerType.MANUAL_OR_VOICE,
    val scheduleHour: Int? = null,
    val scheduleMinute: Int? = null,
    val conditionBatteryMin: Int? = null,
    val conditionWifiRequired: Boolean = false,
    val steps: List<RoutineActionStep> = emptyList(),
    val enabled: Boolean = true,
    val lastRunAtMs: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class RoutineRunRecord(
    val id: String,
    val routineId: String,
    val routineName: String,
    val status: ActionStatus,
    val summary: String,
    val startedAtMs: Long,
    val finishedAtMs: Long
)

@Serializable
enum class PlanStepStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    SKIPPED,
    NEEDS_CONFIRMATION,
    NEEDS_USER_ACTION,
    CANCELLED
}

@Serializable
data class TaskPlanStep(
    val index: Int,
    val toolId: String,
    val title: String,
    val argumentsJson: String,
    val riskLevel: RiskLevel,
    val status: PlanStepStatus = PlanStepStatus.PENDING,
    val resultSummary: String = "",
    val verificationNote: String = "",
    val reversible: Boolean = false,
    val undoHint: String? = null
)

@Serializable
data class TaskPlan(
    val id: String,
    val objective: String,
    val steps: List<TaskPlanStep>,
    val isAutopilot: Boolean = false,
    val isPaused: Boolean = false,
    val isCancelled: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class FocusSessionState(
    val active: Boolean = false,
    val label: String = "Deep Focus",
    val durationMinutes: Int = 50,
    val remainingSeconds: Int = 0,
    val dndEnabled: Boolean = false,
    val targetAppPackage: String? = null,
    val startedAtMs: Long = 0L
)

@Serializable
data class MeetingNote(
    val id: String,
    val title: String,
    val consentAcknowledged: Boolean,
    val transcript: String,
    val summary: String,
    val actionItems: List<String>,
    val durationSeconds: Int,
    val createdAtMs: Long = System.currentTimeMillis()
)
