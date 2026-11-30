package com.jarvis.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val isPrivate: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val lastMessagePreview: String
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId"), Index("timestampMs")]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val text: String,
    val thinkingSummary: String?,
    val toolResultsJson: String,
    val attachmentsJson: String,
    val modelUsed: String?,
    val inputTokens: Int,
    val outputTokens: Int,
    val timestampMs: Long
)

@Entity(tableName = "memory_facts", indices = [Index("category"), Index("key")])
data class MemoryFactEntity(
    @PrimaryKey val id: String,
    val category: String,
    val key: String,
    val value: String,
    val confidence: Float,
    val source: String,
    val expiresAtMs: Long?,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "contact_aliases")
data class ContactAliasEntity(
    @PrimaryKey val alias: String,
    val displayName: String,
    val phoneNumber: String,
    val contactLookupKey: String?,
    val confirmedByUser: Boolean,
    val updatedAtMs: Long
)

@Entity(tableName = "knowledge_docs")
data class KnowledgeDocEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sourceUri: String,
    val mimeType: String,
    val chunkCount: Int,
    val charCount: Int,
    val addedAtMs: Long
)

@Entity(
    tableName = "knowledge_chunks",
    foreignKeys = [
        ForeignKey(
            entity = KnowledgeDocEntity::class,
            parentColumns = ["id"],
            childColumns = ["docId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("docId")]
)
data class KnowledgeChunkEntity(
    @PrimaryKey val id: String,
    val docId: String,
    val docTitle: String,
    val chunkIndex: Int,
    val content: String
)

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val triggerPhrase: String,
    val triggerType: String,
    val scheduleHour: Int?,
    val scheduleMinute: Int?,
    val conditionBatteryMin: Int?,
    val conditionWifiRequired: Boolean,
    val stepsJson: String,
    val enabled: Boolean,
    val lastRunAtMs: Long?,
    val createdAtMs: Long
)

@Entity(tableName = "routine_runs", indices = [Index("routineId"), Index("startedAtMs")])
data class RoutineRunEntity(
    @PrimaryKey val id: String,
    val routineId: String,
    val routineName: String,
    val status: String,
    val summary: String,
    val startedAtMs: Long,
    val finishedAtMs: Long
)

@Entity(tableName = "audit_logs", indices = [Index("timestampMs"), Index("status")])
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val toolId: String,
    val actionTitle: String,
    val status: String,
    val riskLevel: String,
    val permissionsUsedJson: String,
    val summary: String,
    val verificationNote: String,
    val replayArgumentsJson: String?,
    val timestampMs: Long
)

@Entity(tableName = "api_usage", indices = [Index("timestampMs"), Index("provider")])
data class ApiUsageEntity(
    @PrimaryKey val id: String,
    val provider: String,
    val model: String,
    val inputTokens: Long,
    val outputTokens: Long,
    val voiceChars: Long,
    val sttSeconds: Long,
    val estimatedCostUsd: Double,
    val timestampMs: Long
)

@Entity(tableName = "notes_tasks", indices = [Index("kind"), Index("completed")])
data class NoteOrTaskEntity(
    @PrimaryKey val id: String,
    val kind: String, // NOTE, TASK, SHOPPING, REMINDER
    val title: String,
    val body: String,
    val completed: Boolean,
    val dueAtMs: Long?,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "notification_digest", indices = [Index("postedAtMs"), Index("packageName")])
data class NotificationDigestEntity(
    @PrimaryKey val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val body: String,
    val postedAtMs: Long,
    val dismissed: Boolean
)

@Entity(tableName = "meeting_notes", indices = [Index("createdAtMs")])
data class MeetingNoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val consentAcknowledged: Boolean,
    val transcript: String,
    val summary: String,
    val actionItemsJson: String,
    val durationSeconds: Int,
    val createdAtMs: Long
)
