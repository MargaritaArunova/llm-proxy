package ru.llmproxy.llm

interface LlmClient {
    fun complete(model: String, prompt: String, maxTokens: Int?): LlmResult
}

data class LlmResult(
    val content: String,
    val promptTokens: Int,
    val completionTokens: Int
)

class UpstreamException(val code: String) : RuntimeException(code)
