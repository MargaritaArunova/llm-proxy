package ru.llmproxy

import org.junit.jupiter.api.Test
import ru.llmproxy.security.Tokens
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecurityApiTest : ApiTestBase() {

    @Test
    fun missingAndInvalidTokensAreRejected() {
        assertError(performPost("/api/v1/requests", null,
            """{"model":"model-a","prompt":"hello"}"""), 401, "unauthorized")
        assertError(performPost("/api/v1/requests", "wrong-token",
            """{"model":"model-a","prompt":"hello"}"""), 401, "unauthorized")
        assertError(performGet("/api/v1/requests", null), 401, "unauthorized")
        assertError(performGet("/api/v1/profile/$dev1Id", null), 401, "unauthorized")
        assertError(performGet("/api/v1/me", "not-a-token"), 401, "unauthorized")
        assertEquals(0, llm.calls.get())
    }

    @Test
    fun rolesAreEnforcedOnEveryOperation() {
        assertError(performPost("/api/v1/requests", analystToken,
            """{"model":"model-a","prompt":"hello"}"""), 403, "forbidden")
        assertError(performGet("/api/v1/requests", analystToken), 403, "forbidden")
        assertError(performGet("/api/v1/profile/$dev1Id", dev1Token), 403, "forbidden")
        assertError(performGet("/api/v1/profile/$dev2Id", dev1Token), 403, "forbidden")
        assertEquals(0, llm.calls.get())

        val devMe = tree(performGet("/api/v1/me", dev1Token))
        assertEquals("developer", devMe.get("role").asText())
        assertEquals("dev1", devMe.get("login").asText())
        val analystMe = tree(performGet("/api/v1/me", analystToken))
        assertEquals("analyst", analystMe.get("role").asText())
    }

    @Test
    fun promptsAreNotStoredInDatabaseOrReturned() {
        val marker = "PROMPT_SECRET_MARKER_777"
        val ok = performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"$marker"}""")
        assertEquals(200, status(ok))
        assertFalse(body(ok).contains(marker))
        assertFalse(body(performGet("/api/v1/requests", dev1Token)).contains(marker))
        assertFalse(dumpDatabase().contains(marker))

        llm.error = ru.llmproxy.llm.UpstreamException("upstream_unavailable")
        val failedMarker = "FAILED_PROMPT_MARKER_888"
        val failed = performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"$failedMarker"}""")
        assertEquals(502, status(failed))
        assertFalse(body(failed).contains(failedMarker))
        assertFalse(dumpDatabase().contains(failedMarker))
    }

    @Test
    fun tokensAreStoredOnlyAsSha256Hash() {
        val accountsDump = dumpTable("accounts")
        assertFalse(accountsDump.contains(dev1Token))
        assertFalse(accountsDump.contains(analystToken))

        val hash = jdbcTemplate.queryForObject(
            "SELECT token_hash FROM accounts WHERE login = 'dev1'", String::class.java
        )
        assertEquals(Tokens.sha256Hex(dev1Token), hash)
        assertEquals(64, hash!!.length)
    }

    @Test
    fun malformedJsonAndInvalidFieldsDoNotCreateRequests() {
        assertError(performPost("/api/v1/requests", dev1Token, "{"), 400, "invalid_json")
        assertError(performPost("/api/v1/requests", dev1Token, "[]"), 400, "invalid_json")
        assertError(performPost("/api/v1/requests", dev1Token, ""), 400, "invalid_json")
        assertError(performPost("/api/v1/requests", dev1Token, "not json"), 400, "invalid_json")

        assertError(performPost("/api/v1/requests", dev1Token, """{"model":"m"}"""),
            422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token, """{"prompt":"hi"}"""),
            422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":"m","prompt":"   "}"""), 422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":123,"prompt":"hi"}"""), 422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":"m;DROP TABLE accounts","prompt":"hi"}"""), 422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":"${"m".repeat(101)}","prompt":"hi"}"""), 422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":"m","prompt":"${"a".repeat(20_001)}"}"""), 422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":"m","prompt":"hi","max_tokens":0}"""), 422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":"m","prompt":"hi","max_tokens":4097}"""), 422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":"m","prompt":"hi","max_tokens":1.5}"""), 422, "validation_error")
        assertError(performPost("/api/v1/requests", dev1Token,
            """{"model":"m","prompt":"hi","max_tokens":"10"}"""), 422, "validation_error")

        assertEquals(0, llm.calls.get())
        assertEquals(0, tree(performGet("/api/v1/requests", dev1Token)).get("items").size())
    }

    @Test
    fun oversizedBodyIsRejected() {
        val payload = """{"model":"m","prompt":"${"a".repeat(70_000)}"}"""
        assertError(performPost("/api/v1/requests", dev1Token, payload), 413, "payload_too_large")
        assertEquals(0, llm.calls.get())
    }

    @Test
    fun malformedQueryAndInjectionLikeInputsReturnClientErrors() {
        assertError(performGet("/api/v1/requests", dev1Token, mapOf("limit" to "%zz")),
            400, "invalid_query")
        assertError(performGet("/api/v1/requests", dev1Token, mapOf("limit" to "1 OR 1=1")),
            400, "invalid_query")
        assertError(performGet("/api/v1/profile/1%20OR%201=1", analystToken),
            400, "invalid_developer_id")
        assertError(performGet("/api/v1/profile/-1", analystToken),
            400, "invalid_developer_id")
        assertError(performGet("/api/v1/profile/999999", analystToken), 404, "not_found")
    }

    @Test
    fun upstreamKeyDoesNotAppearInResponsesOrDatabase() {
        val ok = performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"hello"}""")
        llm.error = ru.llmproxy.llm.UpstreamException("upstream_unavailable")
        val failed = performPost("/api/v1/requests", dev1Token,
            """{"model":"model-a","prompt":"hello"}""")
        assertEquals(502, status(failed))
        assertFalse(body(ok).contains("super-secret-upstream-key"))
        assertFalse(body(failed).contains("super-secret-upstream-key"))
        assertFalse(dumpDatabase().contains("super-secret-upstream-key"))
    }

    @Test
    fun meResponseDoesNotLeakTokenOrHash() {
        val result = performGet("/api/v1/me", dev1Token)
        assertEquals(200, status(result))
        val text = body(result)
        assertFalse(text.contains(dev1Token))
        assertFalse(text.contains(Tokens.sha256Hex(dev1Token)))
        assertTrue(text.contains("\"login\":\"dev1\""))
    }

    private fun dumpDatabase(): String = dumpTable("accounts") + "\n" + dumpTable("llm_requests")
}
