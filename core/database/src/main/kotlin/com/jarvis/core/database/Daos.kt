package com.jarvis.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAtMs DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversation(id: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(entity: ConversationEntity)

    @Query("UPDATE conversations SET title = :title, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun renameConversation(id: String, title: String, updatedAtMs: Long)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("DELETE FROM conversations WHERE isPrivate = 1")
    suspend fun purgePrivateConversations()

    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY timestampMs ASC")
    fun observeMessages(conversationId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY timestampMs ASC")
    suspend fun getMessagesOnce(conversationId: String): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages WHERE text LIKE '%' || :query || '%' ORDER BY timestampMs DESC LIMIT 50")
    suspend fun searchMessages(query: String): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(entity: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE conversationId = :conversationId")
    suspend fun clearMessagesForConversation(conversationId: String)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_facts ORDER BY updatedAtMs DESC")
    fun observeAllFacts(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts WHERE expiresAtMs IS NULL OR expiresAtMs > :nowMs ORDER BY updatedAtMs DESC")
    suspend fun getActiveFacts(nowMs: Long): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFact(entity: MemoryFactEntity)

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteFact(id: String)

    @Query("DELETE FROM memory_facts")
    suspend fun deleteAllFacts()

    @Query("SELECT * FROM contact_aliases ORDER BY alias ASC")
    fun observeAliases(): Flow<List<ContactAliasEntity>>

    @Query("SELECT * FROM contact_aliases")
    suspend fun getAllAliases(): List<ContactAliasEntity>

    @Query("SELECT * FROM contact_aliases WHERE LOWER(alias) = LOWER(:alias) LIMIT 1")
    suspend fun findAlias(alias: String): ContactAliasEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlias(entity: ContactAliasEntity)

    @Query("DELETE FROM contact_aliases WHERE alias = :alias")
    suspend fun deleteAlias(alias: String)

    @Query("SELECT * FROM knowledge_docs ORDER BY addedAtMs DESC")
    fun observeKnowledgeDocs(): Flow<List<KnowledgeDocEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDoc(doc: KnowledgeDocEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunks(chunks: List<KnowledgeChunkEntity>)

    @Query("SELECT * FROM knowledge_chunks")
    suspend fun getAllChunks(): List<KnowledgeChunkEntity>

    @Query("DELETE FROM knowledge_docs WHERE id = :docId")
    suspend fun deleteDoc(docId: String)
}

@Dao
interface RoutineDao {
    @Query("SELECT * FROM routines ORDER BY createdAtMs DESC")
    fun observeRoutines(): Flow<List<RoutineEntity>>

    @Query("SELECT * FROM routines WHERE enabled = 1")
    suspend fun getEnabledRoutines(): List<RoutineEntity>

    @Query("SELECT * FROM routines WHERE id = :id")
    suspend fun getRoutine(id: String): RoutineEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRoutine(entity: RoutineEntity)

    @Query("UPDATE routines SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM routines WHERE id = :id")
    suspend fun deleteRoutine(id: String)

    @Query("SELECT * FROM routine_runs ORDER BY startedAtMs DESC LIMIT 100")
    fun observeRuns(): Flow<List<RoutineRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: RoutineRunEntity)
}

@Dao
interface AuditAndUsageDao {
    @Query("SELECT * FROM audit_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeAuditLogs(): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentAuditLogs(limit: Int): List<AuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLog(entry: AuditLogEntity)

    @Query("DELETE FROM audit_logs")
    suspend fun clearAuditLogs()

    @Query("SELECT * FROM api_usage ORDER BY timestampMs DESC LIMIT 250")
    fun observeUsage(): Flow<List<ApiUsageEntity>>

    @Query("SELECT * FROM api_usage WHERE timestampMs >= :sinceMs")
    suspend fun getUsageSince(sinceMs: Long): List<ApiUsageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsage(entry: ApiUsageEntity)

    @Query("DELETE FROM api_usage")
    suspend fun clearUsage()
}

@Dao
interface ProductivityDao {
    @Query("SELECT * FROM notes_tasks ORDER BY completed ASC, updatedAtMs DESC")
    fun observeNotesAndTasks(): Flow<List<NoteOrTaskEntity>>

    @Query("SELECT * FROM notes_tasks WHERE kind = :kind AND completed = 0 ORDER BY updatedAtMs DESC")
    suspend fun getOpenByKind(kind: String): List<NoteOrTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: NoteOrTaskEntity)

    @Query("UPDATE notes_tasks SET completed = :completed, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun setCompleted(id: String, completed: Boolean, updatedAtMs: Long)

    @Query("DELETE FROM notes_tasks WHERE id = :id")
    suspend fun deleteItem(id: String)

    @Query("SELECT * FROM notification_digest WHERE dismissed = 0 ORDER BY postedAtMs DESC LIMIT 100")
    fun observeActiveNotifications(): Flow<List<NotificationDigestEntity>>

    @Query("SELECT * FROM notification_digest WHERE dismissed = 0 ORDER BY postedAtMs DESC LIMIT 50")
    suspend fun getActiveNotificationsOnce(): List<NotificationDigestEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotification(item: NotificationDigestEntity)

    @Query("UPDATE notification_digest SET dismissed = 1 WHERE key = :key")
    suspend fun dismissNotification(key: String)

    @Query("DELETE FROM notification_digest")
    suspend fun clearNotifications()

    @Query("SELECT * FROM meeting_notes ORDER BY createdAtMs DESC")
    fun observeMeetings(): Flow<List<MeetingNoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMeeting(note: MeetingNoteEntity)

    @Query("DELETE FROM meeting_notes WHERE id = :id")
    suspend fun deleteMeeting(id: String)
}
