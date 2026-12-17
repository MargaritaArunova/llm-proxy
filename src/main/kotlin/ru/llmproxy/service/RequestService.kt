package ru.llmproxy.service

import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.llmproxy.api.ApiException
import ru.llmproxy.api.CreateRequestDto
import ru.llmproxy.api.CreateRequestResponse
import ru.llmproxy.api.RequestListResponse
import ru.llmproxy.api.RequestMetadataResponse
import ru.llmproxy.domain.AccountEntity
import ru.llmproxy.domain.LlmRequestEntity
import ru.llmproxy.llm.LlmClient
import ru.llmproxy.llm.UpstreamException
import ru.llmproxy.repository.LlmRequestRepository
import java.time.OffsetDateTime
import java.time.ZoneOffset

@Service
class RequestService(
    private val requestRepository: LlmRequestRepository,
    private val llmClient: LlmClient
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun create(account: AccountEntity, dto: CreateRequestDto): CreateRequestResponse {
        val model = dto.model!!
        val prompt = dto.prompt!!
        val entity = LlmRequestEntity(
            accountId = account.id!!,
            model = model,
            status = "pending",
            latencyMs = 0,
            createdAt = OffsetDateTime.now(ZoneOffset.UTC)
        )
        requestRepository.save(entity)
        val started = System.nanoTime()
        try {
            val result = llmClient.complete(model, prompt, dto.maxTokens)
            entity.latencyMs = elapsedMs(started)
            entity.status = "completed"
            entity.promptTokens = result.promptTokens
            entity.completionTokens = result.completionTokens
            requestRepository.save(entity)
            return CreateRequestResponse(
                requestId = entity.id!!,
                status = "completed",
                content = result.content,
                promptTokens = result.promptTokens,
                completionTokens = result.completionTokens
            )
        } catch (e: UpstreamException) {
            entity.latencyMs = elapsedMs(started)
            entity.status = "failed"
            entity.errorCode = e.code
            requestRepository.save(entity)
            throw ApiException(HttpStatus.BAD_GATEWAY, e.code, "upstream request failed", entity.id)
        } catch (e: RuntimeException) {
            entity.latencyMs = elapsedMs(started)
            entity.status = "failed"
            entity.errorCode = "internal_error"
            requestRepository.save(entity)
            log.error("LLM request failed with internal error: {}", e.javaClass.simpleName)
            throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "Internal server error", entity.id)
        }
    }

    @Transactional(readOnly = true)
    fun list(account: AccountEntity, limit: Int): RequestListResponse {
        val rows = requestRepository.findByAccountIdOrderByCreatedAtDescIdDesc(
            account.id!!,
            PageRequest.of(0, limit)
        )
        return RequestListResponse(rows.map { it.toMetadata() })
    }

    private fun elapsedMs(startedNanos: Long): Long = (System.nanoTime() - startedNanos) / 1_000_000

    private fun LlmRequestEntity.toMetadata() = RequestMetadataResponse(
        id = id!!,
        model = model,
        status = status,
        promptTokens = promptTokens,
        completionTokens = completionTokens,
        latencyMs = latencyMs,
        errorCode = errorCode,
        createdAt = createdAt
    )
}
