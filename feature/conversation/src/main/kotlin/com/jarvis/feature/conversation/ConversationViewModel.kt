package com.jarvis.feature.conversation

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.core.database.ConversationDao
import com.jarvis.core.database.ConversationEntity
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.AiMode
import com.jarvis.core.model.ChatAttachment
import com.jarvis.core.model.ChatMessage
import com.jarvis.core.model.ChatRole
import com.jarvis.core.model.ConversationSummary
import com.jarvis.core.model.ToolExecutionResult
import com.jarvis.core.security.SecretRedactor
import com.jarvis.service.JarvisCoordinator
import com.jarvis.vision.VisionProcessor
import com.jarvis.voice.VoiceAudioEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ConversationViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val conversationDao: ConversationDao,
    private val settingsRepository: SettingsRepository,
    private val coordinator: JarvisCoordinator,
    private val visionProcessor: VisionProcessor,
    private val voiceAudioEngine: VoiceAudioEngine,
    private val json: Json
) : ViewModel() {

    val activeConversationId: StateFlow<String> = coordinator.activeConversationId
    val isBusy: StateFlow<Boolean> = coordinator.isBusy
    val streamingText: StateFlow<String> = coordinator.streamingAssistantText
    val thinkingText: StateFlow<String> = coordinator.streamingThinkingText

    private val _pendingAttachments = MutableStateFlow<List<Pair<ChatAttachment, String?>>>(emptyList())
    val pendingAttachments: StateFlow<List<Pair<ChatAttachment, String?>>> = _pendingAttachments.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<ChatMessage>>(emptyList())
    val searchResults: StateFlow<List<ChatMessage>> = _searchResults.asStateFlow()

    private val _isPrivateSession = MutableStateFlow(false)
    val isPrivateSession: StateFlow<Boolean> = _isPrivateSession.asStateFlow()

    private val _speakReplies = MutableStateFlow(false)
    val speakReplies: StateFlow<Boolean> = _speakReplies.asStateFlow()

    val settings = settingsRepository.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        com.jarvis.core.model.AssistantSettings()
    )

    val conversations: StateFlow<List<ConversationSummary>> = conversationDao.observeConversations()
        .map { list ->
            list.map {
                ConversationSummary(
                    id = it.id,
                    title = it.title,
                    isPrivate = it.isPrivate,
                    createdAtMs = it.createdAtMs,
                    updatedAtMs = it.updatedAtMs,
                    lastMessagePreview = it.lastMessagePreview
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages: StateFlow<List<ChatMessage>> = activeConversationId
        .flatMapLatest { id -> conversationDao.observeMessages(id) }
        .map { entities ->
            entities.map { e ->
                ChatMessage(
                    id = e.id,
                    conversationId = e.conversationId,
                    role = runCatching { ChatRole.valueOf(e.role) }.getOrDefault(ChatRole.ASSISTANT),
                    text = e.text,
                    thinkingSummary = e.thinkingSummary,
                    toolResults = runCatching { json.decodeFromString<List<ToolExecutionResult>>(e.toolResultsJson) }.getOrDefault(emptyList()),
                    attachments = runCatching { json.decodeFromString<List<ChatAttachment>>(e.attachmentsJson) }.getOrDefault(emptyList()),
                    modelUsed = e.modelUsed,
                    inputTokens = e.inputTokens,
                    outputTokens = e.outputTokens,
                    timestampMs = e.timestampMs
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank() && _pendingAttachments.value.isEmpty()) return
        val attItems = _pendingAttachments.value.map { it.first }
        val images = _pendingAttachments.value.mapNotNull { it.second }
        _pendingAttachments.value = emptyList()

        coordinator.submitTextOrMultimodalTurn(
            conversationId = activeConversationId.value,
            userText = trimmed.ifBlank { "Please analyze the attached file(s)." },
            isPrivate = _isPrivateSession.value,
            speakReply = _speakReplies.value,
            attachments = attItems,
            base64Images = images
        )
    }

    fun startVoiceTurn() = coordinator.triggerInteractiveVoiceTurn(speakGreeting = false)
    fun stopActive() = coordinator.stopCurrentTurn()

    fun setAiMode(mode: AiMode) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(aiMode = mode, claudeModelId = mode.defaultModelId) }
        }
    }

    fun toggleSpeakReplies() {
        _speakReplies.value = !_speakReplies.value
    }

    fun newConversation(privateSession: Boolean) {
        val id = UUID.randomUUID().toString()
        _isPrivateSession.value = privateSession
        coordinator.setActiveConversation(id)
    }

    fun selectConversation(summary: ConversationSummary) {
        _isPrivateSession.value = summary.isPrivate
        coordinator.setActiveConversation(summary.id)
    }

    fun renameConversation(id: String, newTitle: String) {
        viewModelScope.launch {
            conversationDao.renameConversation(id, newTitle.trim().ifBlank { "JARVIS Chat" }, System.currentTimeMillis())
        }
    }

    fun deleteConversation(id: String) {
        viewModelScope.launch {
            conversationDao.deleteConversation(id)
            if (activeConversationId.value == id) {
                newConversation(false)
            }
        }
    }

    fun purgePrivateSessions() {
        viewModelScope.launch {
            conversationDao.purgePrivateConversations()
        }
    }

    fun regenerateLastAssistantMessage() {
        val list = messages.value
        val lastUser = list.lastOrNull { it.role == ChatRole.USER } ?: return
        sendMessage(lastUser.text)
    }

    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share JARVIS response").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun updateSearch(query: String) {
        _searchQuery.value = query
        viewModelScope.launch {
            if (query.isBlank()) {
                _searchResults.value = emptyList()
            } else {
                _searchResults.value = conversationDao.searchMessages(query).map { e ->
                    ChatMessage(
                        id = e.id,
                        conversationId = e.conversationId,
                        role = runCatching { ChatRole.valueOf(e.role) }.getOrDefault(ChatRole.ASSISTANT),
                        text = e.text,
                        timestampMs = e.timestampMs
                    )
                }
            }
        }
    }

    fun attachDocumentOrImage(uri: Uri) {
        viewModelScope.launch {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val name = queryDisplayName(uri)
            if (mime.startsWith("image/") || mime.contains("pdf")) {
                visionProcessor.analyzeUri(uri, includeBase64ForCloud = mime.startsWith("image/")).onSuccess { res ->
                    val att = ChatAttachment(
                        id = UUID.randomUUID().toString(),
                        displayName = name,
                        mimeType = mime,
                        localUri = uri.toString(),
                        extractedText = res.extractedText
                    )
                    _pendingAttachments.value = _pendingAttachments.value + (att to res.base64Jpeg)
                }
            } else {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                }
                val att = ChatAttachment(
                    id = UUID.randomUUID().toString(),
                    displayName = name,
                    mimeType = mime,
                    localUri = uri.toString(),
                    extractedText = SecretRedactor.redact(raw.take(8000))
                )
                _pendingAttachments.value = _pendingAttachments.value + (att to null)
            }
        }
    }

    fun removePendingAttachment(id: String) {
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.first.id == id }
    }

    private fun queryDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0).orEmpty().ifBlank { "attachment" }
        }
        return uri.lastPathSegment ?: "attachment"
    }
}
