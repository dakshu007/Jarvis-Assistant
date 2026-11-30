package com.jarvis.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AiMode(
    val label: String,
    val description: String,
    val defaultModelId: String,
    val effort: String,
    val useThinking: Boolean
) {
    FAST(
        label = "Fast",
        description = "Ultra-low latency for quick questions and tool dispatch",
        defaultModelId = ClaudeModelCatalog.HAIKU_5_5,
        effort = "low",
        useThinking = false
    ),
    SMART(
        label = "Smart",
        description = "Balanced intelligence and speed for everyday reasoning",
        defaultModelId = ClaudeModelCatalog.SONNET_5_5,
        effort = "medium",
        useThinking = false
    ),
    DEEP_THINKING(
        label = "Deep Thinking",
        description = "Extended adaptive reasoning for multi-step planning and analysis",
        defaultModelId = ClaudeModelCatalog.OPUS_5_5,
        effort = "high",
        useThinking = true
    ),
    AUTOMATIC(
        label = "Automatic",
        description = "Routes simple commands locally and scales Claude tiers dynamically",
        defaultModelId = ClaudeModelCatalog.SONNET_5_5,
        effort = "medium",
        useThinking = true
    )
}

@Serializable
data class ClaudeModelInfo(
    val id: String,
    val displayName: String,
    val tier: String,
    val inputUsdPerMillion: Double,
    val outputUsdPerMillion: Double,
    val supportsThinking: Boolean = true,
    val supportsVision: Boolean = true
)

object ClaudeModelCatalog {
    const val HAIKU_5_5 = "claude-haiku-5-5"
    const val SONNET_5_5 = "claude-sonnet-5-5"
    const val OPUS_5_5 = "claude-opus-5-5"
    const val FABLE_5_2 = "claude-fable-5-2"
    const val SONNET_4_6 = "claude-sonnet-4-6"
    const val OPUS_4_6 = "claude-opus-4-6"
    const val HAIKU_4_5 = "claude-haiku-4-5"

    val defaultModels: List<ClaudeModelInfo> = listOf(
        ClaudeModelInfo(
            id = HAIKU_5_5,
            displayName = "Claude Haiku 5.5",
            tier = "Fast",
            inputUsdPerMillion = 1.0,
            outputUsdPerMillion = 5.0
        ),
        ClaudeModelInfo(
            id = SONNET_5_5,
            displayName = "Claude Sonnet 5.5",
            tier = "Smart",
            inputUsdPerMillion = 3.0,
            outputUsdPerMillion = 15.0
        ),
        ClaudeModelInfo(
            id = OPUS_5_5,
            displayName = "Claude Opus 5.5",
            tier = "Deep Thinking",
            inputUsdPerMillion = 15.0,
            outputUsdPerMillion = 75.0
        ),
        ClaudeModelInfo(
            id = FABLE_5_2,
            displayName = "Claude Fable 5.2",
            tier = "Max Reasoning",
            inputUsdPerMillion = 15.0,
            outputUsdPerMillion = 75.0
        ),
        ClaudeModelInfo(
            id = SONNET_4_6,
            displayName = "Claude Sonnet 4.6",
            tier = "Smart Legacy",
            inputUsdPerMillion = 3.0,
            outputUsdPerMillion = 15.0
        ),
        ClaudeModelInfo(
            id = HAIKU_4_5,
            displayName = "Claude Haiku 4.5",
            tier = "Fast Legacy",
            inputUsdPerMillion = 1.0,
            outputUsdPerMillion = 5.0
        )
    )

    fun estimateCostUsd(modelId: String, inputTokens: Long, outputTokens: Long): Double {
        val model = defaultModels.find { it.id == modelId } ?: defaultModels[1]
        return (inputTokens / 1_000_000.0) * model.inputUsdPerMillion +
            (outputTokens / 1_000_000.0) * model.outputUsdPerMillion
    }
}

@Serializable
enum class ChatRole {
    USER,
    ASSISTANT,
    SYSTEM,
    TOOL
}

@Serializable
data class ChatAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val localUri: String,
    val extractedText: String? = null
)

@Serializable
data class ChatMessage(
    val id: String,
    val conversationId: String,
    val role: ChatRole,
    val text: String,
    val thinkingSummary: String? = null,
    val toolResults: List<ToolExecutionResult> = emptyList(),
    val attachments: List<ChatAttachment> = emptyList(),
    val modelUsed: String? = null,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val isStreaming: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class ConversationSummary(
    val id: String,
    val title: String,
    val isPrivate: Boolean = false,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val lastMessagePreview: String = ""
)

@Serializable
enum class CommandIntentKind {
    LOCAL_DEVICE_ACTION,
    QUESTION,
    DEVICE_ACTION_CLOUD,
    ROUTINE_CREATION,
    INFORMATION_RETRIEVAL,
    CLARIFICATION,
    AUTHORIZATION_REQUIRED,
    MULTI_STEP_TASK
}
