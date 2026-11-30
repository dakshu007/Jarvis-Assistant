package com.jarvis.ai

import com.jarvis.core.database.ApiUsageEntity
import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.model.AiMode
import com.jarvis.core.model.ClaudeModelCatalog
import com.jarvis.core.model.ClaudeModelInfo
import com.jarvis.core.model.ToolContract
import com.jarvis.core.network.HttpStatusException
import com.jarvis.core.network.SseFlowReader
import com.jarvis.core.network.StreamingClient
import com.jarvis.core.security.SecretRedactor
import com.jarvis.core.security.SecureVault
import com.jarvis.core.security.VaultKeys
import java.util.Calendar
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class ClaudeConversationTurn(
    val role: String, // "user" or "assistant"
    val content: JsonArray
)

@Serializable
data class ClaudeToolCall(
    val id: String,
    val name: String,
    val input: JsonObject
)

sealed interface ClaudeStreamDelta {
    data class TextDelta(val text: String) : ClaudeStreamDelta
    data class ThinkingDelta(val thinking: String) : ClaudeStreamDelta
    data class ToolUseStarted(val id: String, val name: String) : ClaudeStreamDelta
    data class Completed(
        val fullText: String,
        val thinkingText: String,
        val toolCalls: List<ClaudeToolCall>,
        val stopReason: String,
        val inputTokens: Long,
        val outputTokens: Long,
        val modelUsed: String
    ) : ClaudeStreamDelta

    data class Failed(val message: String, val code: Int? = null) : ClaudeStreamDelta
}

@Singleton
class ClaudeApiClient @Inject constructor(
    private val httpClient: OkHttpClient,
    @StreamingClient private val streamingClient: OkHttpClient,
    private val secureVault: SecureVault,
    private val auditAndUsageDao: AuditAndUsageDao,
    private val json: Json
) {
    internal var baseUrl = "https://api.anthropic.com/v1"
    private val apiVersion = "2026-10-21"

    suspend fun testConnection(overrideKey: String? = null): Result<List<ClaudeModelInfo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val key = overrideKey?.takeIf { it.isNotBlank() }
                    ?: secureVault.getSecret(VaultKeys.ANTHROPIC_API_KEY)
                    ?: error("Anthropic API key is not configured.")

                val request = Request.Builder()
                    .url("$baseUrl/models")
                    .header("x-api-key", key)
                    .header("anthropic-version", apiVersion)
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { res ->
                    if (!res.isSuccessful) {
                        val body = runCatching { res.body.string() }.getOrDefault("")
                        throw HttpStatusException(res.code, SecretRedactor.redact(body))
                    }
                    val root = json.parseToJsonElement(res.body.string()).jsonObject
                    val data = root["data"]?.jsonArray ?: JsonArray(emptyList())
                    val fetched = data.mapNotNull { el ->
                        val obj = el.jsonObject
                        val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val display = obj["display_name"]?.jsonPrimitive?.content ?: id
                        val matched = ClaudeModelCatalog.defaultModels.find { it.id == id }
                        matched ?: ClaudeModelInfo(
                            id = id,
                            displayName = display,
                            tier = "Anthropic",
                            inputUsdPerMillion = 3.0,
                            outputUsdPerMillion = 15.0
                        )
                    }
                    fetched.ifEmpty { ClaudeModelCatalog.defaultModels }
                }
            }
        }

    fun streamMessages(
        systemPrompt: String,
        messages: List<ClaudeConversationTurn>,
        tools: List<ToolContract>,
        aiMode: AiMode,
        explicitModelId: String,
        dailyTokenBudget: Long,
        maxTokens: Int = 4096
    ): Flow<ClaudeStreamDelta> = flow {
        val apiKey = secureVault.getSecret(VaultKeys.ANTHROPIC_API_KEY)
        if (apiKey.isNullOrBlank()) {
            emit(ClaudeStreamDelta.Failed("Anthropic API key is missing. Add it in Settings or Onboarding.", 401))
            return@flow
        }

        // Enforce daily token budget
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val todayTokens = auditAndUsageDao.getUsageSince(startOfDay)
            .filter { it.provider == "Anthropic" }
            .sumOf { it.inputTokens + it.outputTokens }
        if (dailyTokenBudget > 0 && todayTokens >= dailyTokenBudget) {
            emit(ClaudeStreamDelta.Failed("Daily Anthropic token budget ($dailyTokenBudget tokens) reached. Increase budget in Settings or use Offline Core.", 429))
            return@flow
        }

        val resolvedModel = when (aiMode) {
            AiMode.FAST -> ClaudeModelCatalog.HAIKU_5_5
            AiMode.SMART -> explicitModelId.ifBlank { ClaudeModelCatalog.SONNET_5_5 }
            AiMode.DEEP_THINKING -> ClaudeModelCatalog.OPUS_5_5
            AiMode.AUTOMATIC -> explicitModelId.ifBlank { ClaudeModelCatalog.SONNET_5_5 }
        }

        val payload = buildJsonObject {
            put("model", resolvedModel)
            put("max_tokens", maxTokens)
            put("stream", true)
            put("system", systemPrompt)
            if (aiMode.useThinking && !resolvedModel.contains("haiku")) {
                put("thinking", buildJsonObject {
                    put("type", "adaptive")
                    put("display", "summarized")
                })
                put("output_config", buildJsonObject {
                    put("effort", aiMode.effort)
                })
            }
            if (tools.isNotEmpty()) {
                put("tools", buildToolsJson(tools))
            }
            put("messages", buildJsonArray {
                messages.forEach { turn ->
                    add(buildJsonObject {
                        put("role", turn.role)
                        put("content", turn.content)
                    })
                }
            })
        }

        val request = Request.Builder()
            .url("$baseUrl/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", apiVersion)
            .header("content-type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val textBuilder = StringBuilder()
        val thinkingBuilder = StringBuilder()
        val activeToolBlocks = mutableMapOf<Int, Pair<String, String>>() // index -> (id, name)
        val toolInputBuffers = mutableMapOf<Int, StringBuilder>()
        val completedToolCalls = mutableListOf<ClaudeToolCall>()
        var inputTokens = 0L
        var outputTokens = 0L
        var stopReason = "end_turn"

        try {
            SseFlowReader.stream(streamingClient, request).collect { sse ->
                if (sse.data == "[DONE]") return@collect
                val obj = runCatching { json.parseToJsonElement(sse.data).jsonObject }.getOrNull() ?: return@collect
                val eventType = obj["type"]?.jsonPrimitive?.content ?: sse.event

                when (eventType) {
                    "message_start" -> {
                        val usage = obj["message"]?.jsonObject?.get("usage")?.jsonObject
                        inputTokens = usage?.get("input_tokens")?.jsonPrimitive?.content?.toLongOrNull() ?: inputTokens
                    }

                    "content_block_start" -> {
                        val index = obj["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                        val block = obj["content_block"]?.jsonObject
                        if (block?.get("type")?.jsonPrimitive?.content == "tool_use") {
                            val id = block["id"]?.jsonPrimitive?.content ?: UUID.randomUUID().toString()
                            val name = block["name"]?.jsonPrimitive?.content ?: ""
                            activeToolBlocks[index] = id to name
                            toolInputBuffers[index] = StringBuilder()
                            emit(ClaudeStreamDelta.ToolUseStarted(id, name))
                        }
                    }

                    "content_block_delta" -> {
                        val index = obj["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                        val delta = obj["delta"]?.jsonObject ?: return@collect
                        when (delta["type"]?.jsonPrimitive?.content) {
                            "text_delta" -> {
                                val chunk = delta["text"]?.jsonPrimitive?.content.orEmpty()
                                if (chunk.isNotEmpty()) {
                                    textBuilder.append(chunk)
                                    emit(ClaudeStreamDelta.TextDelta(chunk))
                                }
                            }
                            "thinking_delta" -> {
                                val chunk = delta["thinking"]?.jsonPrimitive?.content.orEmpty()
                                if (chunk.isNotEmpty()) {
                                    thinkingBuilder.append(chunk)
                                    emit(ClaudeStreamDelta.ThinkingDelta(chunk))
                                }
                            }
                            "input_json_delta" -> {
                                val partial = delta["partial_json"]?.jsonPrimitive?.content.orEmpty()
                                toolInputBuffers.getOrPut(index) { StringBuilder() }.append(partial)
                            }
                        }
                    }

                    "content_block_stop" -> {
                        val index = obj["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                        val toolInfo = activeToolBlocks.remove(index)
                        val rawArgs = toolInputBuffers.remove(index)?.toString().orEmpty()
                        if (toolInfo != null) {
                            val parsedArgs = runCatching {
                                if (rawArgs.isBlank()) JsonObject(emptyMap())
                                else json.parseToJsonElement(rawArgs).jsonObject
                            }.getOrElse { JsonObject(emptyMap()) }
                            completedToolCalls.add(ClaudeToolCall(toolInfo.first, toolInfo.second, parsedArgs))
                        }
                    }

                    "message_delta" -> {
                        val delta = obj["delta"]?.jsonObject
                        stopReason = delta?.get("stop_reason")?.jsonPrimitive?.content ?: stopReason
                        val usage = obj["usage"]?.jsonObject
                        outputTokens = usage?.get("output_tokens")?.jsonPrimitive?.content?.toLongOrNull() ?: outputTokens
                    }

                    "error" -> {
                        val errMsg = obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: "Claude API error"
                        emit(ClaudeStreamDelta.Failed(SecretRedactor.redact(errMsg)))
                    }
                }
            }

            // Record usage telemetry
            auditAndUsageDao.insertUsage(
                ApiUsageEntity(
                    id = UUID.randomUUID().toString(),
                    provider = "Anthropic",
                    model = resolvedModel,
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    voiceChars = 0L,
                    sttSeconds = 0L,
                    estimatedCostUsd = ClaudeModelCatalog.estimateCostUsd(resolvedModel, inputTokens, outputTokens),
                    timestampMs = System.currentTimeMillis()
                )
            )

            emit(
                ClaudeStreamDelta.Completed(
                    fullText = textBuilder.toString(),
                    thinkingText = thinkingBuilder.toString(),
                    toolCalls = completedToolCalls,
                    stopReason = stopReason,
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    modelUsed = resolvedModel
                )
            )
        } catch (e: HttpStatusException) {
            val friendly = when (e.statusCode) {
                401 -> "Invalid Anthropic API key (401). Please verify your key in Settings."
                429 -> "Anthropic rate limit or credit limit reached (429). Falling back or try shortly."
                529 -> "Anthropic API temporarily overloaded (529). Please retry."
                else -> "Anthropic API error (${e.statusCode}): ${e.safeBody}"
            }
            emit(ClaudeStreamDelta.Failed(friendly, e.statusCode))
        } catch (t: Throwable) {
            emit(ClaudeStreamDelta.Failed(SecretRedactor.redact(t.message ?: "Network error connecting to Claude.")))
        }
    }

    private fun buildToolsJson(tools: List<ToolContract>): JsonArray = buildJsonArray {
        tools.forEach { tool ->
            add(buildJsonObject {
                put("name", tool.id)
                put("description", "[${tool.riskLevel.label}] ${tool.description}")
                put("input_schema", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        tool.parameters.forEach { p ->
                            put(p.name, buildJsonObject {
                                put("type", p.type)
                                put("description", p.description)
                                if (p.enumValues.isNotEmpty()) {
                                    put("enum", buildJsonArray { p.enumValues.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                                }
                            })
                        }
                    })
                    val required = tool.parameters.filter { it.required }
                    if (required.isNotEmpty()) {
                        put("required", buildJsonArray {
                            required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.name)) }
                        })
                    }
                })
            })
        }
    }
}
