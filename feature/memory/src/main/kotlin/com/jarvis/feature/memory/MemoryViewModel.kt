package com.jarvis.feature.memory

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.core.database.NoteOrTaskEntity
import com.jarvis.core.database.ProductivityDao
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.AssistantSettings
import com.jarvis.core.model.ContactAlias
import com.jarvis.core.model.KnowledgeDocument
import com.jarvis.core.model.KnowledgeSearchResult
import com.jarvis.core.model.MemoryCategory
import com.jarvis.core.model.MemoryFact
import com.jarvis.memory.MemoryRepository
import com.jarvis.vision.VisionProcessor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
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
class MemoryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val settingsRepository: SettingsRepository,
    private val productivityDao: ProductivityDao,
    private val visionProcessor: VisionProcessor
) : ViewModel() {

    val facts: StateFlow<List<MemoryFact>> = memoryRepository.observeFacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val aliases: StateFlow<List<ContactAlias>> = memoryRepository.observeAliases()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val docs: StateFlow<List<KnowledgeDocument>> = memoryRepository.observeKnowledgeDocs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notesAndTasks: StateFlow<List<NoteOrTaskEntity>> = productivityDao.observeNotesAndTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AssistantSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AssistantSettings())

    private val _vaultResults = MutableStateFlow<List<KnowledgeSearchResult>>(emptyList())
    val vaultResults: StateFlow<List<KnowledgeSearchResult>> = _vaultResults.asStateFlow()

    private val _exportedJson = MutableStateFlow<String?>(null)
    val exportedJson: StateFlow<String?> = _exportedJson.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun clearMessage() { _statusMessage.value = null }
    fun clearExport() { _exportedJson.value = null }

    fun toggleMemoryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(memoryEnabled = enabled) }
        }
    }

    fun addFact(category: MemoryCategory, key: String, value: String) {
        viewModelScope.launch {
            memoryRepository.saveFact(category, key, value, source = "manual").fold(
                onSuccess = { _statusMessage.value = "Saved memory fact." },
                onFailure = { _statusMessage.value = it.message }
            )
        }
    }

    fun deleteFact(id: String) {
        viewModelScope.launch { memoryRepository.deleteFact(id) }
    }

    fun wipeAllMemory() {
        viewModelScope.launch {
            memoryRepository.clearAllMemories()
            _statusMessage.value = "All personal memory facts deleted."
        }
    }

    fun addAlias(alias: String, displayName: String, phone: String) {
        if (alias.isBlank() || phone.isBlank()) return
        viewModelScope.launch {
            memoryRepository.saveAlias(alias, displayName.ifBlank { alias }, phone)
            _statusMessage.value = "Saved alias '$alias' -> ${displayName.ifBlank { alias }}."
        }
    }

    fun deleteAlias(alias: String) {
        viewModelScope.launch { memoryRepository.deleteAlias(alias) }
    }

    fun importDocumentToVault(uri: Uri) {
        viewModelScope.launch {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val title = queryName(uri)
            val text = if (mime.contains("pdf")) {
                visionProcessor.extractPdfText(uri).getOrElse { "" }
            } else if (mime.startsWith("image/")) {
                visionProcessor.analyzeUri(uri).getOrNull()?.extractedText.orEmpty()
            } else {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                }
            }
            if (text.isBlank()) {
                _statusMessage.value = "Could not extract readable text from $title."
            } else {
                val doc = memoryRepository.indexKnowledgeDocument(title, uri.toString(), mime, text)
                _statusMessage.value = "Indexed '${doc.title}' (${doc.chunkCount} chunks)."
            }
        }
    }

    fun searchVault(query: String) {
        viewModelScope.launch {
            _vaultResults.value = memoryRepository.searchKnowledgeVault(query)
        }
    }

    fun deleteVaultDoc(docId: String) {
        viewModelScope.launch { memoryRepository.deleteKnowledgeDocument(docId) }
    }

    fun addNoteOrTask(kind: String, title: String) {
        if (title.isBlank()) return
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            productivityDao.upsertItem(
                NoteOrTaskEntity(
                    id = UUID.randomUUID().toString(),
                    kind = kind,
                    title = title.trim(),
                    body = "",
                    completed = false,
                    dueAtMs = null,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            )
        }
    }

    fun toggleNoteDone(id: String, completed: Boolean) {
        viewModelScope.launch { productivityDao.setCompleted(id, completed, System.currentTimeMillis()) }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch { productivityDao.deleteItem(id) }
    }

    fun exportMemory() {
        viewModelScope.launch { _exportedJson.value = memoryRepository.exportMemoryJson() }
    }

    private fun queryName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0).orEmpty().ifBlank { "Document" }
        }
        return uri.lastPathSegment ?: "Document"
    }
}
