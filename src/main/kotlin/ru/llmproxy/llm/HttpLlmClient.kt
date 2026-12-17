package ru.llmproxy.llm

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import ru.llmproxy.config.UpstreamProperties
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets

@Component
class HttpLlmClient(
    private val properties: UpstreamProperties,
    private val objectMapper: ObjectMapper
) : LlmClient {

    private val restClient: RestClient = RestClient.builder()
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                val timeoutMs = properties.timeoutSeconds.coerceIn(1, 3600) * 1000
                setConnectTimeout(timeoutMs)
                setReadTimeout(timeoutMs)
            }
        )
        .build()

    override fun complete(model: String, prompt: String, maxTokens: Int?): LlmResult {
        if (properties.url.isBlank()) {
            throw UpstreamException("upstream_not_configured")
        }
        val payload = objectMapper.writeValueAsString(UpstreamRequest(model, prompt, maxTokens))
        val raw = try {
            restClient.post()
                .uri(properties.url)
                .contentType(MediaType.APPLICATION_JSON)
                .headers { headers ->
                    if (properties.apiKey.isNotBlank()) {
                        headers.setBearerAuth(properties.apiKey)
                    }
                }
                .body(payload)
                .exchange { _, response ->
                    if (!response.statusCode.is2xxSuccessful) {
                        throw UpstreamException("upstream_http_error")
                    }
                    String(response.body.readAllBytes(), StandardCharsets.UTF_8)
                }
        } catch (e: UpstreamException) {
            throw e
        } catch (e: ResourceAccessException) {
            if (isTimeout(e)) {
                throw UpstreamException("upstream_timeout")
            }
            throw UpstreamException("upstream_unavailable")
        } catch (_: RestClientException) {
            throw UpstreamException("upstream_unavailable")
        } catch (e: IOException) {
            if (isTimeout(e)) {
                throw UpstreamException("upstream_timeout")
            }
            throw UpstreamException("upstream_unavailable")
        }

        val parsed = try {
            objectMapper.readValue(raw, UpstreamResponse::class.java)
        } catch (_: Exception) {
            throw UpstreamException("upstream_bad_response")
        }
        val content = parsed.content
        val promptTokens = parsed.usage?.promptTokens
        val completionTokens = parsed.usage?.completionTokens
        if (content == null || promptTokens == null || completionTokens == null ||
            promptTokens < 0 || completionTokens < 0
        ) {
            throw UpstreamException("upstream_bad_response")
        }
        return LlmResult(content, promptTokens, completionTokens)
    }

    private fun isTimeout(e: Throwable): Boolean {
        var current: Throwable? = e
        while (current != null) {
            if (current is SocketTimeoutException) {
                return true
            }
            current = current.cause
        }
        return false
    }
}

@JsonInclude(JsonInclude.Include.NON_NULL)
internal data class UpstreamRequest(
    val model: String,
    val prompt: String,
    val maxTokens: Int? = null
)

internal data class UpstreamResponse(
    val content: String? = null,
    val usage: Usage? = null
)

internal data class Usage(
    val promptTokens: Int? = null,
    val completionTokens: Int? = null
)
