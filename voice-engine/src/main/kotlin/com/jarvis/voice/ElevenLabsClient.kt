package com.jarvis.voice

import android.util.Base64
import com.jarvis.core.database.ApiUsageEntity
import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.model.ElevenLabsVoice
import com.jarvis.core.model.SpeechLanguage
import com.jarvis.core.network.HttpStatusException
import com.jarvis.core.network.StreamingClient
import com.jarvis.core.security.SecretRedactor
import com.jarvis.core.security.SecureVault
import com.jarvis.core.security.VaultKeys
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class ElevenLabsSubscriptionStatus(
    val tier: String,
    val characterCount: Long,
    val characterLimit: Long
)

sealed interface SttStreamEvent {
    data class Partial(val text: String) : SttStreamEvent
    data class Committed(val text: String) : SttStreamEvent
    data class Error(val message: String) : SttStreamEvent
}

@Singleton
class ElevenLabsClient @Inject constructor(
    private val httpClient: OkHttpClient,
    @StreamingClient private val streamingClient: OkHttpClient,
    private val secureVault: SecureVault,
    private val auditAndUsageDao: AuditAndUsageDao,
    private val json: Json
) {
    private val restBase = "https://api.elevenlabs.io/v1"

    suspend fun checkHealth(overrideKey: String? = null): Result<ElevenLabsSubscriptionStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val key = overrideKey?.takeIf { it.isNotBlank() }
                    ?: secureVault.getSecret(VaultKeys.ELEVENLABS_API_KEY)
                    ?: error("ElevenLabs API key not configured.")

                val req = Request.Builder()
                    .url("$restBase/user/subscription")
                    .header("xi-api-key", key)
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        val err = runCatching { res.body.string() }.getOrDefault("")
                        throw HttpStatusException(res.code, SecretRedactor.redact(err))
                    }
                    val obj = json.parseToJsonElement(res.body.string()).jsonObject
                    ElevenLabsSubscriptionStatus(
                        tier = obj["tier"]?.jsonPrimitive?.content ?: "standard",
                        characterCount = obj["character_count"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
                        characterLimit = obj["character_limit"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    )
                }
            }
        }

    suspend fun fetchVoices(overrideKey: String? = null): Result<List<ElevenLabsVoice>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val key = overrideKey?.takeIf { it.isNotBlank() }
                    ?: secureVault.getSecret(VaultKeys.ELEVENLABS_API_KEY)
                    ?: error("ElevenLabs API key not configured.")
                val req = Request.Builder()
                    .url("$restBase/voices")
                    .header("xi-api-key", key)
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        throw HttpStatusException(res.code, "Unable to fetch ElevenLabs voices")
                    }
                    val root = json.parseToJsonElement(res.body.string()).jsonObject
                    val arr = root["voices"]?.jsonArray ?: return@use emptyList()
                    arr.mapNotNull { el ->
                        val v = el.jsonObject
                        val id = v["voice_id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val name = v["name"]?.jsonPrimitive?.content ?: id
                        val category = v["category"]?.jsonPrimitive?.content ?: "premade"
                        val desc = v["description"]?.jsonPrimitive?.content.orEmpty()
                        val preview = v["preview_url"]?.jsonPrimitive?.content
                        ElevenLabsVoice(id, name, category, desc, preview)
                    }
                }
            }
        }

    /**
     * Streams TTS audio chunks via ElevenLabs WebSocket stream-input API (pcm_24000).
     * Falls back to REST stream endpoint if WebSocket fails.
     */
    suspend fun synthesizePcmStreaming(
        text: String,
        voiceId: String,
        modelId: String,
        speed: Float,
        onPcmChunk: suspend (ByteArray) -> Unit,
        isCancelled: () -> Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val key = secureVault.getSecret(VaultKeys.ELEVENLABS_API_KEY)
        if (key.isNullOrBlank()) return@withContext Result.failure(IllegalStateException("Missing ElevenLabs API key"))

        val wsResult = runCatching {
            val done = CompletableDeferred<Unit>()
            val wsUrl = "wss://api.elevenlabs.io/v1/text-to-speech/$voiceId/stream-input" +
                "?model_id=$modelId&output_format=pcm_24000&optimize_streaming_latency=3"
            val req = Request.Builder()
                .url(wsUrl)
                .header("xi-api-key", key)
                .build()

            val chunkChannel = Channel<ByteArray>(Channel.UNLIMITED)
            val ws = streamingClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val bosPayload = buildJsonObject {
                        put("text", " ")
                        put("voice_settings", buildJsonObject {
                            put("stability", 0.5)
                            put("similarity_boost", 0.78)
                            put("speed", speed.coerceIn(0.7f, 1.2f))
                        })
                    }
                    webSocket.send(bosPayload.toString())
                    webSocket.send(buildJsonObject {
                        put("text", text)
                        put("try_trigger_generation", true)
                    }.toString())
                    webSocket.send(buildJsonObject { put("text", "") }.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (isCancelled()) {
                        webSocket.close(1000, "Barge-in")
                        chunkChannel.close()
                        done.complete(Unit)
                        return
                    }
                    val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                    val audioB64 = obj["audio"]?.jsonPrimitive?.content
                    if (!audioB64.isNullOrBlank()) {
                        val pcm = Base64.decode(audioB64, Base64.DEFAULT)
                        chunkChannel.trySend(pcm)
                    }
                    val isFinal = obj["isFinal"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true
                    if (isFinal) {
                        chunkChannel.close()
                        done.complete(Unit)
                        webSocket.close(1000, "Done")
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    chunkChannel.close(t)
                    if (!done.isCompleted) done.completeExceptionally(t)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    chunkChannel.close()
                    if (!done.isCompleted) done.complete(Unit)
                }
            })

            for (pcm in chunkChannel) {
                if (isCancelled()) {
                    ws.close(1000, "Cancelled")
                    break
                }
                onPcmChunk(pcm)
            }
            done.await()
        }

        if (wsResult.isSuccess) {
            recordTtsUsage(modelId, text.length.toLong())
            return@withContext Result.success(Unit)
        }

        // REST PCM streaming fallback
        val restRes = runCatching {
            val payload = buildJsonObject {
                put("text", text)
                put("model_id", modelId)
                put("voice_settings", buildJsonObject {
                    put("stability", 0.5)
                    put("similarity_boost", 0.78)
                    put("speed", speed.coerceIn(0.7f, 1.2f))
                })
            }
            val req = Request.Builder()
                .url("$restBase/text-to-speech/$voiceId/stream?output_format=pcm_24000")
                .header("xi-api-key", key)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            streamingClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw HttpStatusException(res.code, "ElevenLabs TTS failed")
                val source = res.body.source()
                val buf = ByteArray(4096)
                while (!isCancelled()) {
                    val read = source.read(buf)
                    if (read <= 0) break
                    onPcmChunk(buf.copyOf(read))
                }
            }
        }
        if (restRes.isSuccess) recordTtsUsage(modelId, text.length.toLong())
        return@withContext restRes
    }

    /**
     * Opens an ElevenLabs Realtime STT WebSocket session for 16kHz mono PCM audio chunks.
     */
    suspend fun openRealtimeSttSession(
        sttModelId: String,
        language: SpeechLanguage,
        onEvent: (SttStreamEvent) -> Unit
    ): ElevenLabsSttSession? {
        val key = secureVault.getSecret(VaultKeys.ELEVENLABS_API_KEY) ?: return null
        val langParam = if (language.isCodeMixed) "" else "&language_code=${language.code}"
        val url = "wss://api.elevenlabs.io/v1/speech-to-text/realtime" +
            "?model_id=$sttModelId&audio_format=pcm_16000&commit_strategy=vad$langParam"
        val req = Request.Builder()
            .url(url)
            .header("xi-api-key", key)
            .build()

        val ws = streamingClient.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                when (obj["message_type"]?.jsonPrimitive?.content) {
                    "partial_transcript" -> {
                        val t = obj["text"]?.jsonPrimitive?.content.orEmpty()
                        if (t.isNotBlank()) onEvent(SttStreamEvent.Partial(t))
                    }
                    "committed_transcript", "edited_transcript" -> {
                        val t = obj["text"]?.jsonPrimitive?.content.orEmpty()
                        if (t.isNotBlank()) onEvent(SttStreamEvent.Committed(t))
                    }
                    "error", "auth_error" -> {
                        val msg = obj["error"]?.jsonPrimitive?.content ?: obj["message"]?.jsonPrimitive?.content ?: "STT stream error"
                        onEvent(SttStreamEvent.Error(SecretRedactor.redact(msg)))
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onEvent(SttStreamEvent.Error(SecretRedactor.redact(t.message ?: "STT WebSocket failed")))
            }
        })
        return ElevenLabsSttSession(ws) { seconds ->
            auditAndUsageDao.insertUsage(
                ApiUsageEntity(
                    id = UUID.randomUUID().toString(),
                    provider = "ElevenLabs-STT",
                    model = sttModelId,
                    inputTokens = 0L,
                    outputTokens = 0L,
                    voiceChars = 0L,
                    sttSeconds = seconds,
                    estimatedCostUsd = seconds * 0.00015,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun recordTtsUsage(modelId: String, chars: Long) {
        auditAndUsageDao.insertUsage(
            ApiUsageEntity(
                id = UUID.randomUUID().toString(),
                provider = "ElevenLabs-TTS",
                model = modelId,
                inputTokens = 0L,
                outputTokens = 0L,
                voiceChars = chars,
                sttSeconds = 0L,
                estimatedCostUsd = (chars / 1000.0) * 0.15,
                timestampMs = System.currentTimeMillis()
            )
        )
    }
}

class ElevenLabsSttSession(
    private val webSocket: WebSocket,
    private val onRecordSeconds: suspend (Long) -> Unit
) {
    private val startedAtMs = System.currentTimeMillis()

    fun sendPcmChunk(pcm16kBytes: ByteArray, commit: Boolean = false) {
        val encoded = Base64.encodeToString(pcm16kBytes, Base64.NO_WRAP)
        val payload = buildJsonObject {
            put("message_type", "input_audio_chunk")
            put("audio_base_64", encoded)
            if (commit) put("commit", true)
        }
        webSocket.send(payload.toString())
    }

    suspend fun close() {
        runCatching {
            sendPcmChunk(ByteArray(0), commit = true)
            webSocket.close(1000, "Session ended")
        }
        val secs = ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(1L)
        onRecordSeconds(secs)
    }
}
