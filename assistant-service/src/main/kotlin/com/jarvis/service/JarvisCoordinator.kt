package com.jarvis.service

import com.jarvis.ai.ClaudeApiClient
import com.jarvis.ai.ClaudeConversationTurn
import com.jarvis.ai.ClaudeStreamDelta
import com.jarvis.ai.LocalIntentRouter
import com.jarvis.ai.LocalRouteDecision
import com.jarvis.ai.RuntimeSystemPromptBuilder
import com.jarvis.automation.AutomationRepository
import com.jarvis.automation.ContextEngine
import com.jarvis.core.database.ChatMessageEntity
import com.jarvis.core.database.ConversationDao
import com.jarvis.core.database.ConversationEntity
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.ActionStatus
import com.jarvis.core.model.AiMode
import com.jarvis.core.model.ChatAttachment
import com.jarvis.core.model.ChatMessage
import com.jarvis.core.model.ChatRole
import com.jarvis.core.model.RiskLevel
import com.jarvis.core.model.ToolExecutionRequest
import com.jarvis.core.model.ToolExecutionResult
import com.jarvis.core.model.VoiceEngineStage
import com.jarvis.core.permissions.JarvisPermissionManager
import com.jarvis.core.security.PromptInjectionGuard
import com.jarvis.core.security.SecretRedactor
import com.jarvis.device.DeviceToolExecutor
import com.jarvis.device.ToolRegistry
import com.jarvis.memory.MemoryRepository
import com.jarvis.voice.VoiceAudioEngine
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class PendingToolApproval(
    val toolId: String,
    val title: String,
    val description: String,
    val riskLevel: RiskLevel,
    val requireBiometric: Boolean,
    val arguments: JsonObject
)

@Singleton
class JarvisCoordinator @Inject constructor(
    private val localIntentRouter: LocalIntentRouter,
    private val claudeApiClient: ClaudeApiClient,
    private val deviceToolExecutor: DeviceToolExecutor,
    private val voiceAudioEngine: VoiceAudioEngine,
    private val memoryRepository: MemoryRepository,
    private val contextEngine: ContextEngine,
    private val automationRepository: AutomationRepository,
    private val permissionManager: JarvisPermissionManager,
    private val settingsRepository: SettingsRepository,
    private val conversationDao: ConversationDao,
    private val json: Json
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _streamingAssistantText = MutableStateFlow("")
    val streamingAssistantText: StateFlow<String> = _streamingAssistantText.asStateFlow()

    private val _streamingThinkingText = MutableStateFlow("")
    val streamingThinkingText: StateFlow<String> = _streamingThinkingText.asStateFlow()

    private val _pendingApproval = MutableStateFlow<PendingToolApproval?>(null)
    val pendingApproval: StateFlow<PendingToolApproval?> = _pendingApproval.asStateFlow()

    private val _activeConversationId = MutableStateFlow("default_jarvis_session")
    val activeConversationId: StateFlow<String> = _activeConversationId.asStateFlow()

    private var approvalDeferred: CompletableDeferred<Pair<Boolean, Boolean>>? = null
    private var activeJob: Job? = null

    fun setActiveConversation(conversationId: String) {
        _activeConversationId.value = conversationId
    }

    fun resolvePendingApproval(approved: Boolean, biometricVerified: Boolean) {
        approvalDeferred?.complete(approved to biometricVerified)
        _pendingApproval.value = null
    }

    fun stopCurrentTurn() {
        activeJob?.cancel()
        voiceAudioEngine.interruptSpeaking()
        voiceAudioEngine.stopListening()
        automationRepository.cancelActivePlan()
        _isBusy.value = false
        _streamingAssistantText.value = ""
        _streamingThinkingText.value = ""
        voiceAudioEngine.updateStage(VoiceEngineStage.IDLE, "Stopped")
    }

    /**
     * Triggered by "Jarvis" / "Hey Jarvis" wake word or Voice Mode button.
     */
    fun triggerInteractiveVoiceTurn(speakGreeting: Boolean = true) {
        if (_isBusy.value) {
            voiceAudioEngine.interruptSpeaking()
        }
        activeJob?.cancel()
        activeJob = scope.launch {
            val settings = settingsRepository.current()
            val address = settings.personality.formOfAddress.ifBlank { "sir" }
            if (speakGreeting) {
                voiceAudioEngine.speak("Yes, $address. How can I assist you?")
            }
            val sttResult = voiceAudioEngine.captureSingleUtterance(onPartial = {})
            val transcript = sttResult.getOrNull()?.trim().orEmpty()
            if (transcript.isNotBlank()) {
                processUserInputInternal(
                    conversationId = _activeConversationId.value,
                    userText = transcript,
                    isPrivate = false,
                    speakReply = true,
                    attachments = emptyList(),
                    base64Images = emptyList()
                )
            } else {
                voiceAudioEngine.updateStage(VoiceEngineStage.IDLE, "No speech detected")
            }
        }
    }

    fun submitTextOrMultimodalTurn(
        conversationId: String,
        userText: String,
        isPrivate: Boolean,
        speakReply: Boolean,
        attachments: List<ChatAttachment> = emptyList(),
        base64Images: List<String> = emptyList()
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            processUserInputInternal(conversationId, userText, isPrivate, speakReply, attachments, base64Images)
        }
    }

    private suspend fun processUserInputInternal(
        conversationId: String,
        userText: String,
        isPrivate: Boolean,
        speakReply: Boolean,
        attachments: List<ChatAttachment>,
        base64Images: List<String>
    ) {
        _isBusy.value = true
        _streamingAssistantText.value = ""
        _streamingThinkingText.value = ""
        voiceAudioEngine.updateStage(VoiceEngineStage.THINKING, "Processing...")

        try {
            val settings = settingsRepository.current()
            ensureConversationExists(conversationId, isPrivate, userText)
            persistMessage(
                ChatMessage(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversationId,
                    role = ChatRole.USER,
                    text = userText,
                    attachments = attachments
                ),
                isPrivate = isPrivate
            )

            // 1. Check matching saved user routines by trigger phrase
            val matchingRoutine = automationRepository.observeRoutines().first().firstOrNull { r ->
                r.enabled && r.triggerPhrase.isNotBlank() && userText.lowercase().contains(r.triggerPhrase.lowercase())
            }
            if (matchingRoutine != null) {
                val run = automationRepository.runRoutine(matchingRoutine.id)
                val reply = "Routine '${matchingRoutine.name}': ${run.summary}"
                finishAssistantTurn(conversationId, reply, null, emptyList(), "local-routine", 0, 0, isPrivate, speakReply)
                return
            }

            // 2. Local Intent Router (instant / offline / simple actions)
            val route = localIntentRouter.route(
                rawInput = userText,
                personality = settings.personality,
                offlineOnly = settings.offlineMode || settings.privacyMode
            )

            when (route) {
                is LocalRouteDecision.InstantReply -> {
                    finishAssistantTurn(conversationId, route.text, null, emptyList(), "local-router", 0, 0, isPrivate, speakReply)
                    return
                }
                is LocalRouteDecision.DirectTool -> {
                    voiceAudioEngine.updateStage(VoiceEngineStage.EXECUTING_TOOLS, "Executing ${route.toolId}")
                    val res = executeWithApprovalIfNeeded(route.toolId, route.arguments, userText)
                    val reply = res.summary
                    finishAssistantTurn(conversationId, reply, null, listOf(res), "local-tool", 0, 0, isPrivate, speakReply)
                    return
                }
                is LocalRouteDecision.MultiStepOffline -> {
                    val results = mutableListOf<ToolExecutionResult>()
                    for ((toolId, args) in route.steps) {
                        val r = executeWithApprovalIfNeeded(toolId, args, userText)
                        results += r
                        if (r.status == ActionStatus.CANCELLED) break
                    }
                    val reply = results.joinToString("\n") { "• ${it.summary}" }
                    finishAssistantTurn(conversationId, reply, null, results, "local-orchestrator", 0, 0, isPrivate, speakReply)
                    return
                }
                is LocalRouteDecision.CloudReasoning -> {
                    if (settings.offlineMode || settings.privacyMode) {
                        val offlineReply = "Offline or Privacy Mode is enabled, so cloud Claude reasoning is paused. " +
                            "I can still handle calls, apps, alarms, timers, flashlight, volume, notes, reminders, and local Knowledge Vault searches."
                        finishAssistantTurn(conversationId, offlineReply, null, emptyList(), "offline-core", 0, 0, isPrivate, speakReply)
                        return
                    }
                    runClaudeAgenticLoop(
                        conversationId = conversationId,
                        userText = userText,
                        attachments = attachments,
                        base64Images = base64Images,
                        preferFast = route.preferFastTier,
                        preferDeep = route.preferDeepTier,
                        isPrivate = isPrivate,
                        speakReply = speakReply
                    )
                }
            }
        } catch (t: Throwable) {
            val safeErr = SecretRedactor.redact(t.message ?: "Unexpected assistant error")
            finishAssistantTurn(conversationId, "I encountered an issue: $safeErr", null, emptyList(), "error", 0, 0, isPrivate, speakReply)
        } finally {
            _isBusy.value = false
            _streamingAssistantText.value = ""
            _streamingThinkingText.value = ""
        }
    }

    private suspend fun runClaudeAgenticLoop(
        conversationId: String,
        userText: String,
        attachments: List<ChatAttachment>,
        base64Images: List<String>,
        preferFast: Boolean,
        preferDeep: Boolean,
        isPrivate: Boolean,
        speakReply: Boolean
    ) {
        val settings = settingsRepository.current()
        val effectiveMode = when (settings.aiMode) {
            AiMode.AUTOMATIC -> when {
                preferDeep -> AiMode.DEEP_THINKING
                preferFast -> AiMode.FAST
                else -> AiMode.SMART
            }
            else -> settings.aiMode
        }

        val snapshot = contextEngine.capture(includeWeatherFetch = true)
        val memories = if (isPrivate) emptyList() else memoryRepository.searchRelevantFacts(userText, limit = 10)
        val aliases = if (isPrivate) emptyList() else memoryRepository.getAllAliases()
        val permissions = permissionManager.snapshotAll()
        val systemPrompt = RuntimeSystemPromptBuilder.build(
            settings = settings,
            contextSnapshot = snapshot,
            memories = memories,
            aliases = aliases,
            permissions = permissions,
            availableTools = ToolRegistry.allContracts
        )

        // Build turn history from DB (last 10 turns)
        val historyTurns = conversationDao.getMessagesOnce(conversationId)
            .takeLast(12)
            .dropLast(1) // we build current user message with attachments below
            .filter { it.role == ChatRole.USER.name || it.role == ChatRole.ASSISTANT.name }
            .map { msg ->
                ClaudeConversationTurn(
                    role = if (msg.role == ChatRole.USER.name) "user" else "assistant",
                    content = buildJsonArray {
                        add(buildJsonObject { put("type", "text"); put("text", msg.text) })
                    }
                )
            }
            .toMutableList()

        // Current user content with any sanitized document text & vision images
        val currentUserContent = buildJsonArray {
            base64Images.forEach { b64 ->
                add(buildJsonObject {
                    put("type", "image")
                    put("source", buildJsonObject {
                        put("type", "base64")
                        put("media_type", "image/jpeg")
                        put("data", b64)
                    })
                })
            }
            val attachmentContext = attachments.mapNotNull { att ->
                att.extractedText?.takeIf { it.isNotBlank() }?.let { txt ->
                    PromptInjectionGuard.wrapUntrustedData("attachment:${att.displayName}", txt.take(4000)).wrappedText
                }
            }.joinToString("\n\n")
            val combinedText = if (attachmentContext.isBlank()) userText else "$userText\n\n$attachmentContext"
            add(buildJsonObject { put("type", "text"); put("text", combinedText) })
        }
        historyTurns.add(ClaudeConversationTurn("user", currentUserContent))

        val collectedTools = mutableListOf<ToolExecutionResult>()
        val collectedThinking = StringBuilder()
        var totalIn = 0L
        var totalOut = 0L
        var modelUsed = effectiveMode.defaultModelId
        var finalAssistantText = ""

        // Bounded multi-turn tool loop (max 5 tool rounds)
        for (round in 0 until 5) {
            _streamingAssistantText.value = ""
            var completedEvent: ClaudeStreamDelta.Completed? = null
            var failedEvent: ClaudeStreamDelta.Failed? = null

            claudeApiClient.streamMessages(
                systemPrompt = systemPrompt,
                messages = historyTurns,
                tools = ToolRegistry.allContracts,
                aiMode = effectiveMode,
                explicitModelId = settings.claudeModelId,
                dailyTokenBudget = settings.dailyTokenBudget
            ).collect { delta ->
                when (delta) {
                    is ClaudeStreamDelta.TextDelta -> _streamingAssistantText.value += delta.text
                    is ClaudeStreamDelta.ThinkingDelta -> {
                        collectedThinking.append(delta.thinking)
                        _streamingThinkingText.value = collectedThinking.toString()
                    }
                    is ClaudeStreamDelta.ToolUseStarted -> {
                        voiceAudioEngine.updateStage(VoiceEngineStage.EXECUTING_TOOLS, "Running ${delta.name}")
                    }
                    is ClaudeStreamDelta.Completed -> completedEvent = delta
                    is ClaudeStreamDelta.Failed -> failedEvent = delta
                }
            }

            val err = failedEvent
            if (err != null) {
                finishAssistantTurn(
                    conversationId,
                    err.message,
                    collectedThinking.toString().ifBlank { null },
                    collectedTools,
                    "fallback",
                    totalIn.toInt(),
                    totalOut.toInt(),
                    isPrivate,
                    speakReply
                )
                return
            }

            val done = completedEvent ?: break
            totalIn += done.inputTokens
            totalOut += done.outputTokens
            modelUsed = done.modelUsed
            finalAssistantText = done.fullText

            if (done.toolCalls.isEmpty()) break

            // Append assistant tool_use blocks and execute each deterministically
            val assistantContent = buildJsonArray {
                if (done.fullText.isNotBlank()) {
                    add(buildJsonObject { put("type", "text"); put("text", done.fullText) })
                }
                done.toolCalls.forEach { tc ->
                    add(buildJsonObject {
                        put("type", "tool_use")
                        put("id", tc.id)
                        put("name", tc.name)
                        put("input", tc.input)
                    })
                }
            }
            historyTurns.add(ClaudeConversationTurn("assistant", assistantContent))

            val toolResultsContent = buildJsonArray {
                done.toolCalls.forEach { tc ->
                    val execResult = executeWithApprovalIfNeeded(tc.name, tc.input, userText)
                    collectedTools.add(execResult)
                    add(buildJsonObject {
                        put("type", "tool_result")
                        put("tool_use_id", tc.id)
                        put("content", "[status=${execResult.status.name}] ${execResult.summary} ${execResult.verificationNote}")
                        if (execResult.status == ActionStatus.FAILED) put("is_error", true)
                    })
                }
            }
            historyTurns.add(ClaudeConversationTurn("user", toolResultsContent))
        }

        val reply = finalAssistantText.ifBlank {
            if (collectedTools.isNotEmpty()) collectedTools.joinToString("\n") { it.summary }
            else "At your service."
        }
        finishAssistantTurn(
            conversationId,
            reply,
            collectedThinking.toString().ifBlank { null },
            collectedTools,
            modelUsed,
            totalIn.toInt(),
            totalOut.toInt(),
            isPrivate,
            speakReply
        )
    }

    private suspend fun executeWithApprovalIfNeeded(
        toolId: String,
        args: JsonObject,
        sourcePrompt: String
    ): ToolExecutionResult {
        val initial = deviceToolExecutor.execute(
            ToolExecutionRequest(
                callId = UUID.randomUUID().toString(),
                toolId = toolId,
                arguments = args,
                sourcePrompt = sourcePrompt
            )
        )
        if (initial.status != ActionStatus.NEEDS_CONFIRMATION) return initial

        val requireBio = initial.structuredData["requireBiometric"]?.toBooleanStrictOrNull() ?: false
        val contract = ToolRegistry.find(toolId)
        val def = CompletableDeferred<Pair<Boolean, Boolean>>()
        approvalDeferred = def
        voiceAudioEngine.updateStage(VoiceEngineStage.AWAITING_CONFIRMATION, "Confirmation required")
        _pendingApproval.value = PendingToolApproval(
            toolId = toolId,
            title = "Authorize ${contract?.domain?.displayName ?: toolId}",
            description = initial.summary,
            riskLevel = initial.riskLevel,
            requireBiometric = requireBio,
            arguments = args
        )

        val (approved, bioVerified) = def.await()
        approvalDeferred = null
        if (!approved) {
            return initial.copy(status = ActionStatus.CANCELLED, summary = "Cancelled by user.")
        }
        val token = deviceToolExecutor.issueAuthorizationToken(toolId, args.toString())
        return deviceToolExecutor.execute(
            ToolExecutionRequest(
                callId = UUID.randomUUID().toString(),
                toolId = toolId,
                arguments = args,
                authorizationToken = token,
                userConfirmed = true,
                biometricVerified = bioVerified,
                sourcePrompt = sourcePrompt
            )
        )
    }

    private suspend fun finishAssistantTurn(
        conversationId: String,
        text: String,
        thinking: String?,
        tools: List<ToolExecutionResult>,
        modelUsed: String,
        inTokens: Int,
        outTokens: Int,
        isPrivate: Boolean,
        speakReply: Boolean
    ) {
        persistMessage(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                conversationId = conversationId,
                role = ChatRole.ASSISTANT,
                text = text,
                thinkingSummary = thinking,
                toolResults = tools,
                modelUsed = modelUsed,
                inputTokens = inTokens,
                outputTokens = outTokens
            ),
            isPrivate = isPrivate
        )
        if (speakReply) {
            voiceAudioEngine.speak(text)
        } else {
            voiceAudioEngine.updateStage(VoiceEngineStage.IDLE, "Ready")
        }
    }

    private suspend fun ensureConversationExists(id: String, isPrivate: Boolean, firstPrompt: String) {
        val existing = conversationDao.getConversation(id)
        val now = System.currentTimeMillis()
        if (existing == null) {
            conversationDao.upsertConversation(
                ConversationEntity(
                    id = id,
                    title = if (isPrivate) "Private Session" else firstPrompt.take(42).ifBlank { "JARVIS Chat" },
                    isPrivate = isPrivate,
                    createdAtMs = now,
                    updatedAtMs = now,
                    lastMessagePreview = firstPrompt.take(100)
                )
            )
        } else {
            conversationDao.upsertConversation(existing.copy(updatedAtMs = now, lastMessagePreview = firstPrompt.take(100)))
        }
    }

    private suspend fun persistMessage(msg: ChatMessage, isPrivate: Boolean) {
        conversationDao.insertMessage(
            ChatMessageEntity(
                id = msg.id,
                conversationId = msg.conversationId,
                role = msg.role.name,
                text = msg.text,
                thinkingSummary = msg.thinkingSummary,
                toolResultsJson = json.encodeToString(msg.toolResults),
                attachmentsJson = json.encodeToString(msg.attachments),
                modelUsed = msg.modelUsed,
                inputTokens = msg.inputTokens,
                outputTokens = msg.outputTokens,
                timestampMs = msg.timestampMs
            )
        )
        if (isPrivate) {
            // Private sessions never retain long-term memories
            return
        }
    }
}
