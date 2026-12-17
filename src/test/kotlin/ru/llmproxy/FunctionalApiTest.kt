package ru.llmproxy

import com.fasterxml.jackson.databind.JsonNode
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FunctionalApiTest : ApiTestBase() {

    @Test
    fun healthzIsAvailableWithoutAuth() {
        val result = performGet("/healthz", null)
        assertEquals(200, status(result))
        assertEquals("ok", tree(result).get("status").asText())
        assertEquals(0, llm.calls.get())
    }

    @Test
    fun developerCreatesRequestAndSeesMetadataWithoutContent() {
        val created = performPost(
            "/api/v1/requests", dev1Token,
            """{"model":"corp-llm-1","prompt":"hello","max_tokens":100}"""
        )
        assertEquals(200, status(created))
        val body = tree(created)
        val requestId = body.get("request_id").asLong()
        assertTrue(requestId > 0)
        assertEquals("completed", body.get("status").asText())
        assertEquals("ok answer", body.get("content").asText())
        assertEquals(11, body.get("prompt_tokens").asInt())
        assertEquals(7, body.get("completion_tokens").asInt())
        assertEquals(1, llm.calls.get())
        assertEquals("hello", llm.lastPrompt)
        assertEquals(100, llm.lastMaxTokens)

        val listResult = performGet("/api/v1/requests", dev1Token)
        assertEquals(200, status(listResult))
        val items = tree(listResult).get("items")
        assertEquals(1, items.size())
        val item = items.get(0)
        assertEquals(requestId, item.get("id").asLong())
        assertEquals("corp-llm-1", item.get("model").asText())
        assertEquals("completed", item.get("status").asText())
        assertEquals(11, item.get("prompt_tokens").asInt())
        assertEquals(7, item.get("completion_tokens").asInt())
        assertTrue(item.has("latency_ms"))
        assertTrue(item.has("created_at"))
        assertTrue(item.has("error_code"))
        assertTrue(item.get("error_code").isNull)
        assertFalse(item.has("prompt"))
        assertFalse(item.has("content"))
        assertFalse(body(listResult).contains("hello"))
        assertFalse(body(listResult).contains("ok answer"))
    }

    @Test
    fun upstreamFailureIsRecordedAsFailed() {
        llm.error = ru.llmproxy.llm.UpstreamException("upstream_unavailable")

        val response = performPost(
            "/api/v1/requests", dev1Token,
            """{"model":"corp-llm-1","prompt":"hello"}"""
        )
        assertEquals(502, status(response))
        val body = tree(response)
        assertEquals("upstream_unavailable", body.get("error").get("code").asText())
        assertTrue(body.has("request_id"))

        val item = tree(performGet("/api/v1/requests", dev1Token)).get("items").get(0)
        assertEquals("failed", item.get("status").asText())
        assertEquals("upstream_unavailable", item.get("error_code").asText())
        assertTrue(item.get("prompt_tokens").isNull)
        assertTrue(item.get("completion_tokens").isNull)
        assertEquals(1L, requestRepository.count())
    }

    @Test
    fun upstreamTimeoutIsRecordedWithNormalizedCode() {
        llm.error = ru.llmproxy.llm.UpstreamException("upstream_timeout")
        val response = performPost(
            "/api/v1/requests", dev1Token,
            """{"model":"corp-llm-1","prompt":"hello"}"""
        )
        assertEquals(502, status(response))
        assertEquals("upstream_timeout", tree(response).get("error").get("code").asText())
        val item = tree(performGet("/api/v1/requests", dev1Token)).get("items").get(0)
        assertEquals("upstream_timeout", item.get("error_code").asText())
    }

    @Test
    fun analystGetsAggregatedProfileByDeveloperAndModel() {
        llm.result = ru.llmproxy.llm.LlmResult("answer", 10, 5)
        assertEquals(200, status(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"p1"}""")))
        assertEquals(200, status(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"p2"}""")))
        llm.error = ru.llmproxy.llm.UpstreamException("upstream_unavailable")
        assertEquals(502, status(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-b","prompt":"p3"}""")))
        llm.error = null
        llm.result = ru.llmproxy.llm.LlmResult("answer2", 20, 5)
        assertEquals(200, status(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-b","prompt":"p4"}""")))

        val result = performGet("/api/v1/profile/$dev1Id", analystToken)
        assertEquals(200, status(result))
        val profile = tree(result)
        assertEquals(dev1Id, profile.get("developer_id").asLong())
        assertEquals("dev1", profile.get("login").asText())
        assertEquals(4, profile.get("total_requests").asInt())
        assertEquals(3, profile.get("completed_requests").asInt())
        assertEquals(1, profile.get("failed_requests").asInt())
        assertEquals(0, profile.get("pending_requests").asInt())
        assertEquals(40, profile.get("total_prompt_tokens").asLong())
        assertEquals(15, profile.get("total_completion_tokens").asLong())
        assertEquals(0.25, profile.get("error_rate").asDouble(), 0.0001)
        assertTrue(profile.get("avg_latency_ms").asDouble() >= 0.0)
        assertTrue(profile.get("period").get("date_from").isNull)

        val byModel = profile.get("by_model")
        assertEquals(2, byModel.size())
        val modelA = findModel(byModel, "model-a")
        assertNotNull(modelA)
        assertEquals(2, modelA.get("requests").asInt())
        assertEquals(2, modelA.get("completed").asInt())
        assertEquals(0, modelA.get("failed").asInt())
        assertEquals(20, modelA.get("prompt_tokens").asLong())
        assertEquals(10, modelA.get("completion_tokens").asLong())

        val modelB = findModel(byModel, "model-b")
        assertNotNull(modelB)
        assertEquals(2, modelB.get("requests").asInt())
        assertEquals(1, modelB.get("completed").asInt())
        assertEquals(1, modelB.get("failed").asInt())
        assertEquals(20, modelB.get("prompt_tokens").asLong())
        assertFalse(body(result).contains("p1"))
        assertFalse(body(result).contains("answer"))
    }

    private fun findModel(array: JsonNode, model: String): JsonNode? {
        for (i in 0 until array.size()) {
            val item = array.get(i)
            if (item.get("model").asText() == model) {
                return item
            }
        }
        return null
    }

    @Test
    fun profileDateFilterAndPeriodValidation() {
        assertEquals(200, status(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"hello"}""")))
        val today = LocalDate.now(ZoneOffset.UTC).toString()

        val sameDay = tree(performGet(
            "/api/v1/profile/$dev1Id", analystToken,
            mapOf("date_from" to today, "date_to" to today)
        ))
        assertEquals(1, sameDay.get("total_requests").asInt())
        assertEquals(today, sameDay.get("period").get("date_from").asText())

        val oldPeriod = tree(performGet(
            "/api/v1/profile/$dev1Id", analystToken,
            mapOf("date_from" to "2000-01-01", "date_to" to "2000-01-02")
        ))
        assertEquals(0, oldPeriod.get("total_requests").asInt())
        assertEquals(0.0, oldPeriod.get("error_rate").asDouble(), 0.0001)
        assertEquals(0, oldPeriod.get("by_model").size())

        assertError(
            performGet("/api/v1/profile/$dev1Id", analystToken,
                mapOf("date_from" to today, "date_to" to "2000-01-01")),
            400, "invalid_period"
        )
        assertError(
            performGet("/api/v1/profile/$dev1Id", analystToken,
                mapOf("date_from" to "16-12-2026")),
            400, "invalid_date"
        )
    }

    @Test
    fun profileRejectsUnknownAndNonDeveloperTargets() {
        assertError(performGet("/api/v1/profile/999999", analystToken), 404, "not_found")
        assertError(performGet("/api/v1/profile/$analystId", analystToken), 400, "target_not_developer")
        assertError(performGet("/api/v1/profile/abc", analystToken), 400, "invalid_developer_id")
    }

    @Test
    fun requestListLimitIsValidatedAndApplied() {
        assertEquals(200, status(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"first"}""")))
        val secondId = tree(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"second"}""")).get("request_id").asLong()

        val limited = tree(performGet("/api/v1/requests", dev1Token, mapOf("limit" to "1")))
            .get("items")
        assertEquals(1, limited.size())
        assertEquals(secondId, limited.get(0).get("id").asLong())

        assertError(performGet("/api/v1/requests", dev1Token, mapOf("limit" to "0")),
            400, "invalid_query")
        assertError(performGet("/api/v1/requests", dev1Token, mapOf("limit" to "101")),
            400, "invalid_query")
        assertError(performGet("/api/v1/requests", dev1Token, mapOf("limit" to "abc")),
            400, "invalid_query")
    }

    @Test
    fun developerSeesOnlyOwnRequests() {
        val firstId = tree(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"mine"}""")).get("request_id").asLong()
        val secondId = tree(performPost("/api/v1/requests", dev2Token,
            """{"model":"model-a","prompt":"theirs"}""")).get("request_id").asLong()

        val dev1Items = tree(performGet("/api/v1/requests", dev1Token)).get("items")
        assertEquals(1, dev1Items.size())
        assertEquals(firstId, dev1Items.get(0).get("id").asLong())

        val dev2Items = tree(performGet("/api/v1/requests", dev2Token)).get("items")
        assertEquals(1, dev2Items.size())
        assertEquals(secondId, dev2Items.get(0).get("id").asLong())
    }

    @Test
    fun completedMetadataContainsNoPromptOrResponseText() {
        performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"UNIQUE_PROMPT_MARKER_42"}""")
        val list = performGet("/api/v1/requests", dev1Token)
        assertEquals(200, status(list))
        assertFalse(body(list).contains("UNIQUE_PROMPT_MARKER_42"))
        assertFalse(body(list).contains("ok answer"))
    }

    @Test
    fun unknownRouteAndWrongMethodsReturnErrors() {
        assertError(performGet("/api/v1/unknown", dev1Token), 404, "not_found")
        assertError(performPost("/healthz", null, "{}"), 405, "method_not_allowed")
        assertError(performDelete("/api/v1/requests", dev1Token), 405, "method_not_allowed")
        assertError(performPost("/api/v1/profile/$dev1Id", analystToken, "{}"), 405, "method_not_allowed")
    }

    @Test
    fun metadataIsPersistedInDatabase() {
        val requestId = tree(performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"persisted"}""")).get("request_id").asLong()

        val row = requestRepository.findById(requestId).orElse(null)
        assertNotNull(row)
        assertEquals("completed", row.status)
        assertEquals(11, row.promptTokens)
        assertEquals(7, row.completionTokens)
        assertEquals(dev1Id, row.accountId)
        assertEquals(1, tree(performGet("/api/v1/profile/$dev1Id", analystToken))
            .get("total_requests").asInt())
    }
}
