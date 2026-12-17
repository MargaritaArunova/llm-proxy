package ru.llmproxy.api

import com.fasterxml.jackson.annotation.JsonInclude
import org.springframework.http.HttpStatus

class ApiException(
    val status: HttpStatus,
    val code: String,
    message: String,
    val requestId: Long? = null
) : RuntimeException(message)

data class ApiError(
    val code: String,
    val message: String
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ApiErrorResponse(
    val error: ApiError,
    val requestId: Long? = null
)
