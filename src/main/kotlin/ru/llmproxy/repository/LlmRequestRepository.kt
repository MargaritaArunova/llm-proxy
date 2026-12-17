package ru.llmproxy.repository

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import ru.llmproxy.domain.LlmRequestEntity
import java.time.OffsetDateTime

interface LlmRequestRepository : JpaRepository<LlmRequestEntity, Long> {
    fun findByAccountIdOrderByCreatedAtDescIdDesc(accountId: Long, pageable: Pageable): List<LlmRequestEntity>

    fun findByAccountIdOrderByCreatedAtAscIdAsc(accountId: Long): List<LlmRequestEntity>

    fun findByAccountIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAscIdAsc(
        accountId: Long,
        from: OffsetDateTime
    ): List<LlmRequestEntity>

    fun findByAccountIdAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(
        accountId: Long,
        to: OffsetDateTime
    ): List<LlmRequestEntity>

    fun findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(
        accountId: Long,
        from: OffsetDateTime,
        to: OffsetDateTime
    ): List<LlmRequestEntity>
}
