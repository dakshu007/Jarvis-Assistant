package com.jarvis.ai

import com.google.common.truth.Truth.assertThat
import com.jarvis.core.database.ApiUsageEntity
import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.database.AuditLogEntity
import com.jarvis.core.model.AiMode
import com.jarvis.core.model.ConfirmationPolicy
import com.jarvis.core.model.RiskLevel
import com.jarvis.core.model.ToolContract
import com.jarvis.core.model.ToolDomain
import com.jarvis.core.model.ToolParameterSpec
import com.jarvis.core.security.SecureVault
import com.jarvis.core.security.VaultKeys
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test

class ClaudeApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var vault: SecureVault
    private val recordedUsage = mutableListOf<ApiUsageEntity>()
    private lateinit var dao: AuditAndUsageDao

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        vault = mockk()
        recordedUsage.clear()
        dao = object : AuditAndUsageDao {
            override fun observeAuditLogs() = flowOf(emptyList<AuditLogEntity>())
            override suspend fun getRecentAuditLogs(limit: Int) = emptyList<AuditLogEntity>()
            override suspend fun insertAuditLog(entry: AuditLogEntity) = Unit
            override suspend fun clearAuditLogs() = Unit
            override fun observeUsage() = flowOf(emptyList<ApiUsageEntity>())
            override suspend fun getUsageSince(sinceMs: Long) = emptyList<ApiUsageEntity>()
            override suspend fun insertUsage(entry: ApiUsageEntity) { recordedUsage += entry }
            override suspend fun clearUsage() = Unit
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `missing API key fails cleanly without network call`() = runTest {
        coEvery { vault.getSecret(VaultKeys.ANTHROPIC_API_KEY) } returns null
        val client = ClaudeApiClient(
            httpClient = OkHttpClient(),
            streamingClient = OkHttpClient(),
            secureVault = vault,
            auditAndUsageDao = dao,
            json = Json { ignoreUnknownKeys = true }
        )

        val deltas = client.streamMessages(
            systemPrompt = "You are JARVIS",
            messages = listOf(
                ClaudeConversationTurn(
                    "user",
                    buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", "hi") }) }
                )
            ),
            tools = emptyList(),
            aiMode = AiMode.FAST,
            explicitModelId = "claude-haiku-5-5",
            dailyTokenBudget = 100_000L
        ).toList()

        assertThat(deltas).hasSize(1)
        assertThat(deltas.first()).isInstanceOf(ClaudeStreamDelta.Failed::class.java)
    }

    @Test
    fun `streams thinking, text, and tool_use blocks and logs token usage`() = runTest {
        coEvery { vault.getSecret(VaultKeys.ANTHROPIC_API_KEY) } returns "sk-ant-test-key"
        val ssePayload = """
            event: message_start
            data: {"type":"message_start","message":{"usage":{"input_tokens":120}}}

            event: content_block_start
            data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Checking Mom alias"}}

            event: content_block_stop
            data: {"type":"content_block_stop","index":0}

            event: content_block_start
            data: {"type":"content_block_start","index":1,"content_block":{"type":"text","text":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Calling Mom."}}

            event: content_block_stop
            data: {"type":"content_block_stop","index":1}

            event: content_block_start
            data: {"type":"content_block_start","index":2,"content_block":{"type":"tool_use","id":"toolu_01","name":"call_contact"}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"{\"query\":\"Mom\"}"}}

            event: content_block_stop
            data: {"type":"content_block_stop","index":2}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":45}}

            event: message_stop
            data: {"type":"message_stop"}

        """.trimIndent() + "\n"
        server.enqueue(MockResponse().setBody(ssePayload).addHeader("Content-Type", "text/event-stream"))

        val client = ClaudeApiClient(
            httpClient = OkHttpClient(),
            streamingClient = OkHttpClient(),
            secureVault = vault,
            auditAndUsageDao = dao,
            json = Json { ignoreUnknownKeys = true }
        ).apply { baseUrl = server.url("/v1").toString().trimEnd('/') }

        val callContract = ToolContract(
            id = "call_contact",
            domain = ToolDomain.PHONE_CONTACTS,
            description = "Call contact",
            parameters = listOf(ToolParameterSpec("query", "string", "Name", required = true)),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE
        )

        val events = client.streamMessages(
            systemPrompt = "You are JARVIS",
            messages = listOf(
                ClaudeConversationTurn(
                    "user",
                    buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", "Call Mom") }) }
                )
            ),
            tools = listOf(callContract),
            aiMode = AiMode.DEEP_THINKING,
            explicitModelId = "claude-opus-5-5",
            dailyTokenBudget = 100_000L
        ).toList()

        val completed = events.filterIsInstance<ClaudeStreamDelta.Completed>().single()
        assertThat(completed.fullText).isEqualTo("Calling Mom.")
        assertThat(completed.thinkingText).isEqualTo("Checking Mom alias")
        assertThat(completed.toolCalls).hasSize(1)
        assertThat(completed.toolCalls.first().name).isEqualTo("call_contact")
        assertThat(completed.toolCalls.first().input["query"]?.jsonPrimitive?.content).isEqualTo("Mom")
        assertThat(completed.inputTokens).isEqualTo(120L)
        assertThat(completed.outputTokens).isEqualTo(45L)
        assertThat(recordedUsage).hasSize(1)
        assertThat(recordedUsage.first().provider).isEqualTo("Anthropic")
    }
}
