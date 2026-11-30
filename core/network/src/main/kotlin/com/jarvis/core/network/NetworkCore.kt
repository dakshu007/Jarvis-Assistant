package com.jarvis.core.network

import com.jarvis.core.security.SecretRedactor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.BufferedSource

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class StreamingClient

data class SseEvent(
    val event: String,
    val data: String
)

class SecretRedactingInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Enforce HTTPS for external cloud traffic (allow local LAN for Home Assistant / dev webhooks)
        val url = request.url
        if (!url.isHttps && url.host != "localhost" && url.host != "127.0.0.1" && !url.host.startsWith("192.168.") && !url.host.startsWith("10.")) {
            throw SecurityException("Refusing insecure HTTP connection to ${SecretRedactor.redact(url.host)}")
        }
        return chain.proceed(request)
    }
}

object SseFlowReader {
    fun stream(client: OkHttpClient, request: Request): Flow<SseEvent> = callbackFlow {
        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: java.io.IOException) {
                close(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (!res.isSuccessful) {
                        val errBody = runCatching { res.body.string() }.getOrDefault("")
                        close(HttpStatusException(res.code, SecretRedactor.redact(errBody)))
                        return
                    }
                    val source: BufferedSource = res.body.source()
                    var currentEvent = "message"
                    val dataBuilder = StringBuilder()

                    while (!source.exhausted()) {
                        val line = runCatching { source.readUtf8Line() }.getOrNull() ?: break
                        when {
                            line.startsWith("event:") -> {
                                currentEvent = line.removePrefix("event:").trim()
                            }
                            line.startsWith("data:") -> {
                                if (dataBuilder.isNotEmpty()) dataBuilder.append('\n')
                                dataBuilder.append(line.removePrefix("data:").trim())
                            }
                            line.isBlank() -> {
                                if (dataBuilder.isNotEmpty()) {
                                    trySend(SseEvent(currentEvent, dataBuilder.toString()))
                                    dataBuilder.clear()
                                    currentEvent = "message"
                                }
                            }
                        }
                    }
                    if (dataBuilder.isNotEmpty()) {
                        trySend(SseEvent(currentEvent, dataBuilder.toString()))
                    }
                    close()
                }
            }
        })
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)
}

class HttpStatusException(val statusCode: Int, val safeBody: String) :
    Exception("HTTP $statusCode: $safeBody")

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(SecretRedactingInterceptor())
        .build()

    @Provides
    @Singleton
    @StreamingClient
    fun provideStreamingOkHttpClient(base: OkHttpClient): OkHttpClient = base.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
}
