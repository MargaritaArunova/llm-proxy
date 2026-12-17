package ru.llmproxy.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "app.upstream")
data class UpstreamProperties(
    val url: String = "",
    val apiKey: String = "",
    val timeoutSeconds: Int = 10
)
