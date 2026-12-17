package ru.llmproxy.web

import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.llmproxy.api.ApiException
import ru.llmproxy.api.CreateRequestDto
import ru.llmproxy.api.CreateRequestResponse
import ru.llmproxy.api.RequestListResponse
import ru.llmproxy.domain.AccountEntity
import ru.llmproxy.security.ACCOUNT_ATTRIBUTE
import ru.llmproxy.security.RequireRole
import ru.llmproxy.service.RequestService

@RestController
class RequestController(
    private val requestService: RequestService
) {
    @PostMapping("/api/v1/requests")
    @RequireRole("developer")
    fun create(
        @Valid @RequestBody body: CreateRequestDto,
        @RequestAttribute(ACCOUNT_ATTRIBUTE) account: AccountEntity
    ): CreateRequestResponse = requestService.create(account, body)

    @GetMapping("/api/v1/requests")
    @RequireRole("developer")
    fun list(
        @RequestParam(name = "limit", required = false) limit: String?,
        @RequestAttribute(ACCOUNT_ATTRIBUTE) account: AccountEntity
    ): RequestListResponse {
        val parsed = if (limit == null) {
            DEFAULT_LIMIT
        } else {
            limit.toIntOrNull()
                ?: throw ApiException(HttpStatus.BAD_REQUEST, "invalid_query", "limit must be an integer from 1 to 100")
        }
        if (parsed !in 1..100) {
            throw ApiException(HttpStatus.BAD_REQUEST, "invalid_query", "limit must be an integer from 1 to 100")
        }
        return requestService.list(account, parsed)
    }

    companion object {
        private const val DEFAULT_LIMIT = 20
    }
}
