package ru.llmproxy.api

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.time.OffsetDateTime

data class CreateRequestDto(
    @field:NotBlank
    @field:Size(max = 100)
    @field:Pattern(regexp = "^[A-Za-z0-9._:/-]{1,100}$")
    val model: String? = null,

    @field:NotBlank
    @field:Size(max = 20000)
    val prompt: String? = null,

    @field:Min(1)
    @field:Max(4096)
    val maxTokens: Int? = null
)

data class CreateRequestResponse(
    val requestId: Long,
    val status: String,
    val content: String,
    val promptTokens: Int,
    val completionTokens: Int
)

data class RequestMetadataResponse(
    val id: Long,
    val model: String,
    val status: String,
    val promptTokens: Int?,
    val completionTokens: Int?,
    val latencyMs: Long,
    val errorCode: String?,
    val createdAt: OffsetDateTime
)

data class RequestListResponse(
    val items: List<RequestMetadataResponse>
)

data class MeResponse(
    val id: Long,
    val login: String,
    val role: String
)

data class PeriodResponse(
    val dateFrom: String?,
    val dateTo: String?
)

data class ModelProfileResponse(
    val model: String,
    val requests: Int,
    val completed: Int,
    val failed: Int,
    val promptTokens: Long,
    val completionTokens: Long,
    val avgLatencyMs: Double
)

data class ProfileResponse(
    val developerId: Long,
    val login: String,
    val period: PeriodResponse,
    val totalRequests: Int,
    val completedRequests: Int,
    val failedRequests: Int,
    val pendingRequests: Int,
    val totalPromptTokens: Long,
    val totalCompletionTokens: Long,
    val avgLatencyMs: Double,
    val errorRate: Double,
    val byModel: List<ModelProfileResponse>
)
