package com.jarvis.core.network

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test

class SseFlowReaderTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `parses SSE events and data blocks accurately`() = runTest {
        val body = """
            event: content_block_delta
            data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"Yes, sir."}}

            event: message_stop
            data: {"type":"message_stop"}

        """.trimIndent() + "\n"
        server.enqueue(MockResponse().setBody(body).addHeader("Content-Type", "text/event-stream"))

        val req = Request.Builder().url(server.url("/v1/messages")).get().build()
        val events = SseFlowReader.stream(OkHttpClient(), req).toList()

        assertThat(events).hasSize(2)
        assertThat(events[0].event).isEqualTo("content_block_delta")
        assertThat(events[0].data).contains("Yes, sir.")
        assertThat(events[1].event).isEqualTo("message_stop")
    }
}
