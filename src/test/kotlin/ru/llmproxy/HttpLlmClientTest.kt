package ru.llmproxy

import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import ru.llmproxy.config.UpstreamProperties
import ru.llmproxy.llm.HttpLlmClient
import ru.llmproxy.llm.UpstreamException
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith

class HttpLlmClientTest {

    private lateinit var upstream: HttpServer
    private var upstreamPort: Int = 0
    private var upstreamStatus: Int = 200
    private var upstreamBody: String = """{"content":"hi","usage":{"prompt_tokens":3,"completion_tokens":4}}"""
    private var upstreamDelayMs: Long = 0
    private var timeoutSeconds: Int = 3
    private val authHeader = AtomicReference<String?>(null)
    private val requestBody = AtomicReference<String?>(null)
    private val objectMapper = jacksonObjectMapper()
        .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)

    @BeforeEach
    fun startUpstream() {
        upstreamStatus = 200
        upstreamBody = """{"content":"hi","usage":{"prompt_tokens":3,"completion_tokens":4}}"""
        upstreamDelayMs = 0
        timeoutSeconds = 3
        authHeader.set(null)
        requestBody.set(null)
        upstream = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        upstream.createContext("/complete") { exchange ->
            authHeader.set(exchange.requestHeaders.getFirst("Authorization"))
            requestBody.set(String(exchange.requestBody.readAllBytes(), StandardCharsets.UTF_8))
            if (upstreamDelayMs > 0) {
                try {
                    Thread.sleep(upstreamDelayMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            val bytes = upstreamBody.toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.set("Content-Type", "application/json")
            try {
                exchange.sendResponseHeaders(upstreamStatus, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            } catch (_: IOException) {
                // клиент мог разорвать соединение по таймауту
            } finally {
                exchange.close()
            }
        }
        upstream.start()
        upstreamPort = upstream.address.port
    }

    @AfterEach
    fun stopUpstream() {
        upstream.stop(0)
    }

    private fun config(url: String): UpstreamProperties =
        UpstreamProperties(url, "secret-key", timeoutSeconds)

    private fun localConfig(): UpstreamProperties =
        config("http://127.0.0.1:$upstreamPort/complete")

    @Test
    fun sendsModelPromptAndKeyAndParsesResponse() {
        val client = HttpLlmClient(localConfig(), objectMapper)
        val result = client.complete("model-a", "hello", null)
        assertEquals("hi", result.content)
        assertEquals(3, result.promptTokens)
        assertEquals(4, result.completionTokens)
        assertEquals("Bearer secret-key", authHeader.get())

        val sent = objectMapper.readTree(requestBody.get())
        assertEquals("model-a", sent.get("model").asText())
        assertEquals("hello", sent.get("prompt").asText())
        assertFalse(sent.has("max_tokens"))

        client.complete("model-a", "hello", 50)
        val sentWithLimit = objectMapper.readTree(requestBody.get())
        assertEquals(50, sentWithLimit.get("max_tokens").asInt())
    }

    @Test
    fun mapsHttpErrorStatus() {
        upstreamStatus = 500
        upstreamBody = """{"error":"boom"}"""
        val client = HttpLlmClient(localConfig(), objectMapper)
        val error = assertFailsWith<UpstreamException> { client.complete("model-a", "hello", null) }
        assertEquals("upstream_http_error", error.code)
        assertFalse(error.message.orEmpty().contains("secret-key"))
    }

    @Test
    fun mapsBadResponseBody() {
        val client = HttpLlmClient(localConfig(), objectMapper)
        upstreamBody = "not-json"
        var error = assertFailsWith<UpstreamException> { client.complete("model-a", "hello", null) }
        assertEquals("upstream_bad_response", error.code)

        upstreamBody = """{"content":"hi","usage":{"prompt_tokens":-1,"completion_tokens":2}}"""
        error = assertFailsWith<UpstreamException> { client.complete("model-a", "hello", null) }
        assertEquals("upstream_bad_response", error.code)
    }

    @Test
    fun mapsTimeout() {
        timeoutSeconds = 1
        upstreamDelayMs = 1500
        val client = HttpLlmClient(localConfig(), objectMapper)
        val error = assertFailsWith<UpstreamException> { client.complete("model-a", "hello", null) }
        assertEquals("upstream_timeout", error.code)
    }

    @Test
    fun mapsUnavailableAndNotConfigured() {
        val unavailable = HttpLlmClient(config("http://127.0.0.1:1/complete"), objectMapper)
        var error = assertFailsWith<UpstreamException> { unavailable.complete("model-a", "hello", null) }
        assertEquals("upstream_unavailable", error.code)

        val notConfigured = HttpLlmClient(config(""), objectMapper)
        error = assertFailsWith<UpstreamException> { notConfigured.complete("model-a", "hello", null) }
        assertEquals("upstream_not_configured", error.code)
    }
}
