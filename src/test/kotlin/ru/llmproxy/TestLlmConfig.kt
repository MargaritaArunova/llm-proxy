package ru.llmproxy

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import ru.llmproxy.llm.LlmClient
import ru.llmproxy.llm.LlmResult
import ru.llmproxy.llm.UpstreamException
import java.util.concurrent.atomic.AtomicInteger

@TestConfiguration
class TestLlmConfig {
    @Bean
    @Primary
    fun fakeLlmClient(): FakeLlmClient = FakeLlmClient()
}

class FakeLlmClient : LlmClient {
    val calls = AtomicInteger()

    @Volatile
    var result: LlmResult = LlmResult("ok answer", 11, 7)

    @Volatile
    var error: UpstreamException? = null

    @Volatile
    var lastModel: String? = null

    @Volatile
    var lastPrompt: String? = null

    @Volatile
    var lastMaxTokens: Int? = null

    override fun complete(model: String, prompt: String, maxTokens: Int?): LlmResult {
        calls.incrementAndGet()
        lastModel = model
        lastPrompt = prompt
        lastMaxTokens = maxTokens
        error?.let { throw it }
        return result
    }

    fun reset() {
        calls.set(0)
        result = LlmResult("ok answer", 11, 7)
        error = null
        lastModel = null
        lastPrompt = null
        lastMaxTokens = null
    }
}
