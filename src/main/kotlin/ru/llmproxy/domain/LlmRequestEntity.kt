package ru.llmproxy.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.OffsetDateTime
import java.time.ZoneOffset

@Entity
@Table(name = "llm_requests")
class LlmRequestEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "account_id", nullable = false)
    var accountId: Long = 0,
    @Column(nullable = false, length = 100)
    var model: String = "",
    @Column(nullable = false, length = 20)
    var status: String = "pending",
    @Column(name = "prompt_tokens")
    var promptTokens: Int? = null,
    @Column(name = "completion_tokens")
    var completionTokens: Int? = null,
    @Column(name = "latency_ms", nullable = false)
    var latencyMs: Long = 0,
    @Column(name = "error_code", length = 100)
    var errorCode: String? = null,
    @Column(name = "created_at", nullable = false)
    var createdAt: OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC)
)
