package ru.llmproxy.service

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.llmproxy.api.ApiException
import ru.llmproxy.api.ModelProfileResponse
import ru.llmproxy.api.PeriodResponse
import ru.llmproxy.api.ProfileResponse
import ru.llmproxy.domain.LlmRequestEntity
import ru.llmproxy.repository.AccountRepository
import ru.llmproxy.repository.LlmRequestRepository
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneOffset

@Service
class ProfileService(
    private val accountRepository: AccountRepository,
    private val requestRepository: LlmRequestRepository
) {
    @Transactional(readOnly = true)
    fun profile(developerId: Long, from: LocalDate?, to: LocalDate?): ProfileResponse {
        if (from != null && to != null && from > to) {
            throw ApiException(HttpStatus.BAD_REQUEST, "invalid_period", "date_from must not be after date_to")
        }
        val account = accountRepository.findById(developerId).orElse(null)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "not_found", "Developer not found")
        if (account.role != "developer") {
            throw ApiException(HttpStatus.BAD_REQUEST, "target_not_developer", "Target account is not a developer")
        }

        val rows = fetchRows(account.id!!, from, to)
        val total = rows.size
        val completed = rows.count { it.status == "completed" }
        val failed = rows.count { it.status == "failed" }
        val pending = rows.count { it.status == "pending" }
        val totalPromptTokens = rows.sumOf { (it.promptTokens ?: 0).toLong() }
        val totalCompletionTokens = rows.sumOf { (it.completionTokens ?: 0).toLong() }
        val avgLatencyMs = if (total == 0) 0.0 else round2(rows.sumOf { it.latencyMs }.toDouble() / total)
        val errorRate = if (total == 0) 0.0 else round4(failed.toDouble() / total)

        val byModel = rows.groupBy { it.model }
            .toSortedMap()
            .map { (model, modelRows) ->
                ModelProfileResponse(
                    model = model,
                    requests = modelRows.size,
                    completed = modelRows.count { it.status == "completed" },
                    failed = modelRows.count { it.status == "failed" },
                    promptTokens = modelRows.sumOf { (it.promptTokens ?: 0).toLong() },
                    completionTokens = modelRows.sumOf { (it.completionTokens ?: 0).toLong() },
                    avgLatencyMs = if (modelRows.isEmpty()) 0.0
                    else round2(modelRows.sumOf { it.latencyMs }.toDouble() / modelRows.size)
                )
            }

        return ProfileResponse(
            developerId = account.id!!,
            login = account.login,
            period = PeriodResponse(from?.toString(), to?.toString()),
            totalRequests = total,
            completedRequests = completed,
            failedRequests = failed,
            pendingRequests = pending,
            totalPromptTokens = totalPromptTokens,
            totalCompletionTokens = totalCompletionTokens,
            avgLatencyMs = avgLatencyMs,
            errorRate = errorRate,
            byModel = byModel
        )
    }

    private fun fetchRows(accountId: Long, from: LocalDate?, to: LocalDate?): List<LlmRequestEntity> = when {
        from != null && to != null -> requestRepository
            .findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(
                accountId,
                from.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime(),
                to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime()
            )

        from != null -> requestRepository
            .findByAccountIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAscIdAsc(
                accountId,
                from.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime()
            )

        to != null -> requestRepository
            .findByAccountIdAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(
                accountId,
                to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime()
            )

        else -> requestRepository.findByAccountIdOrderByCreatedAtAscIdAsc(accountId)
    }

    private fun round2(value: Double): Double =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    private fun round4(value: Double): Double =
        BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).toDouble()
}
