package com.jarvis.memory

import com.jarvis.core.database.ContactAliasEntity
import com.jarvis.core.database.KnowledgeChunkEntity
import com.jarvis.core.database.KnowledgeDocEntity
import com.jarvis.core.database.MemoryDao
import com.jarvis.core.database.MemoryFactEntity
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.ContactAlias
import com.jarvis.core.model.KnowledgeDocument
import com.jarvis.core.model.KnowledgeSearchResult
import com.jarvis.core.model.MemoryCategory
import com.jarvis.core.model.MemoryFact
import com.jarvis.core.security.SecretRedactor
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class MemoryExportBundle(
    val exportedAtMs: Long,
    val facts: List<MemoryFact>,
    val aliases: List<ContactAlias>
)

/**
 * Lightweight on-device semantic similarity combining token overlap and character trigram cosine.
 */
object SemanticTextScorer {
    fun score(query: String, candidate: String): Double {
        if (query.isBlank() || candidate.isBlank()) return 0.0
        val qTokens = tokenize(query)
        val cTokens = tokenize(candidate)
        val tokenOverlap = if (qTokens.isEmpty()) 0.0 else {
            qTokens.count { qt -> cTokens.any { it.contains(qt) || qt.contains(it) } }.toDouble() / qTokens.size
        }
        val trigramSim = trigramCosine(query.lowercase(), candidate.lowercase())
        return (tokenOverlap * 0.65) + (trigramSim * 0.35)
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9\\u0B80-\\u0BFF\\u0900-\\u097F]+"))
            .filter { it.length >= 2 }
            .toSet()

    private fun trigrams(s: String): Map<String, Int> {
        val clean = "  $s  "
        val map = HashMap<String, Int>()
        for (i in 0..(clean.length - 3)) {
            val tri = clean.substring(i, i + 3)
            map[tri] = (map[tri] ?: 0) + 1
        }
        return map
    }

    private fun trigramCosine(a: String, b: String): Double {
        val va = trigrams(a)
        val vb = trigrams(b)
        if (va.isEmpty() || vb.isEmpty()) return 0.0
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for ((k, v) in va) {
            normA += v * v
            vb[k]?.let { dot += v * it }
        }
        for (v in vb.values) normB += v * v
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom == 0.0) 0.0 else dot / denom
    }
}

@Singleton
class MemoryRepository @Inject constructor(
    private val memoryDao: MemoryDao,
    private val settingsRepository: SettingsRepository,
    private val json: Json
) {
    fun observeFacts(): Flow<List<MemoryFact>> = memoryDao.observeAllFacts().map { list ->
        list.map { it.toDomain() }
    }

    fun observeAliases(): Flow<List<ContactAlias>> = memoryDao.observeAliases().map { list ->
        list.map { it.toDomain() }
    }

    fun observeKnowledgeDocs(): Flow<List<KnowledgeDocument>> = memoryDao.observeKnowledgeDocs().map { list ->
        list.map {
            KnowledgeDocument(
                id = it.id,
                title = it.title,
                sourceUri = it.sourceUri,
                mimeType = it.mimeType,
                chunkCount = it.chunkCount,
                charCount = it.charCount,
                addedAtMs = it.addedAtMs
            )
        }
    }

    suspend fun saveFact(
        category: MemoryCategory,
        key: String,
        value: String,
        source: String = "user",
        expiresAtMs: Long? = null
    ): Result<MemoryFact> {
        val settings = settingsRepository.current()
        if (!settings.memoryEnabled || settings.privacyMode) {
            return Result.failure(IllegalStateException("Personal memory is disabled or Privacy Mode is active."))
        }
        if (SecretRedactor.containsSensitiveSecretOrCredential("$key $value")) {
            return Result.failure(SecurityException("Refusing to store passwords, OTPs, API keys, or payment credentials in memory."))
        }
        val now = System.currentTimeMillis()
        val fact = MemoryFact(
            id = UUID.randomUUID().toString(),
            category = category,
            key = key.trim(),
            value = SecretRedactor.redact(value.trim()),
            source = source,
            expiresAtMs = expiresAtMs,
            createdAtMs = now,
            updatedAtMs = now
        )
        memoryDao.upsertFact(fact.toEntity())
        return Result.success(fact)
    }

    suspend fun updateFact(fact: MemoryFact): Result<Unit> {
        if (SecretRedactor.containsSensitiveSecretOrCredential("${fact.key} ${fact.value}")) {
            return Result.failure(SecurityException("Sensitive credentials cannot be retained in memory."))
        }
        memoryDao.upsertFact(fact.copy(updatedAtMs = System.currentTimeMillis()).toEntity())
        return Result.success(Unit)
    }

    suspend fun deleteFact(id: String) = memoryDao.deleteFact(id)

    suspend fun clearAllMemories() = memoryDao.deleteAllFacts()

    suspend fun saveAlias(
        alias: String,
        displayName: String,
        phoneNumber: String,
        lookupKey: String? = null
    ) {
        memoryDao.upsertAlias(
            ContactAliasEntity(
                alias = alias.trim().lowercase(),
                displayName = displayName.trim(),
                phoneNumber = phoneNumber.trim(),
                contactLookupKey = lookupKey,
                confirmedByUser = true,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun findAlias(alias: String): ContactAlias? =
        memoryDao.findAlias(alias.trim().lowercase())?.toDomain()

    suspend fun getAllAliases(): List<ContactAlias> = memoryDao.getAllAliases().map { it.toDomain() }

    suspend fun deleteAlias(alias: String) = memoryDao.deleteAlias(alias.lowercase())

    suspend fun searchRelevantFacts(query: String, limit: Int = 10): List<MemoryFact> {
        val settings = settingsRepository.current()
        if (!settings.memoryEnabled || settings.privacyMode) return emptyList()
        val active = memoryDao.getActiveFacts(System.currentTimeMillis()).map { it.toDomain() }
        if (query.isBlank()) return active.take(limit)
        return active
            .map { fact -> fact to SemanticTextScorer.score(query, "${fact.key} ${fact.value} ${fact.category.label}") }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    suspend fun indexKnowledgeDocument(
        title: String,
        sourceUri: String,
        mimeType: String,
        rawText: String
    ): KnowledgeDocument {
        val cleanText = SecretRedactor.redact(rawText).trim()
        val docId = UUID.randomUUID().toString()
        val chunks = chunkText(cleanText, chunkSize = 600, overlap = 100)
        val doc = KnowledgeDocEntity(
            id = docId,
            title = title,
            sourceUri = sourceUri,
            mimeType = mimeType,
            chunkCount = chunks.size,
            charCount = cleanText.length,
            addedAtMs = System.currentTimeMillis()
        )
        memoryDao.insertDoc(doc)
        memoryDao.insertChunks(
            chunks.mapIndexed { idx, chunk ->
                KnowledgeChunkEntity(
                    id = "${docId}_$idx",
                    docId = docId,
                    docTitle = title,
                    chunkIndex = idx,
                    content = chunk
                )
            }
        )
        return KnowledgeDocument(docId, title, sourceUri, mimeType, chunks.size, cleanText.length, doc.addedAtMs)
    }

    suspend fun searchKnowledgeVault(query: String, limit: Int = 5): List<KnowledgeSearchResult> {
        val chunks = memoryDao.getAllChunks()
        return chunks
            .map { c ->
                val score = SemanticTextScorer.score(query, "${c.docTitle} ${c.content}")
                KnowledgeSearchResult(c.docId, c.docTitle, c.content, score)
            }
            .filter { it.score > 0.08 }
            .sortedByDescending { it.score }
            .take(limit)
    }

    suspend fun deleteKnowledgeDocument(docId: String) = memoryDao.deleteDoc(docId)

    suspend fun exportMemoryJson(): String {
        val facts = memoryDao.getActiveFacts(System.currentTimeMillis()).map { it.toDomain() }
        val aliases = memoryDao.getAllAliases().map { it.toDomain() }
        return json.encodeToString(MemoryExportBundle(System.currentTimeMillis(), facts, aliases))
    }

    private fun chunkText(text: String, chunkSize: Int, overlap: Int): List<String> {
        if (text.length <= chunkSize) return listOf(text)
        val out = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val end = (start + chunkSize).coerceAtMost(text.length)
            out.add(text.substring(start, end))
            if (end >= text.length) break
            start = (end - overlap).coerceAtLeast(start + 1)
        }
        return out
    }

    private fun MemoryFactEntity.toDomain() = MemoryFact(
        id = id,
        category = runCatching { MemoryCategory.valueOf(category) }.getOrDefault(MemoryCategory.FACT),
        key = key,
        value = value,
        confidence = confidence,
        source = source,
        expiresAtMs = expiresAtMs,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )

    private fun MemoryFact.toEntity() = MemoryFactEntity(
        id = id,
        category = category.name,
        key = key,
        value = value,
        confidence = confidence,
        source = source,
        expiresAtMs = expiresAtMs,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )

    private fun ContactAliasEntity.toDomain() = ContactAlias(
        alias = alias,
        displayName = displayName,
        phoneNumber = phoneNumber,
        contactLookupKey = contactLookupKey,
        confirmedByUser = confirmedByUser,
        updatedAtMs = updatedAtMs
    )
}
