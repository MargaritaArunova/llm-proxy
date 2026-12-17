package ru.llmproxy

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import ru.llmproxy.repository.AccountRepository
import ru.llmproxy.repository.LlmRequestRepository
import ru.llmproxy.service.AccountService
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestLlmConfig::class)
abstract class ApiTestBase {
    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var llm: FakeLlmClient

    @Autowired
    lateinit var requestRepository: LlmRequestRepository

    @Autowired
    lateinit var accountRepository: AccountRepository

    @Autowired
    lateinit var accountService: AccountService

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    protected lateinit var dev1Token: String
    protected lateinit var dev2Token: String
    protected lateinit var analystToken: String
    protected var dev1Id: Long = 0
    protected var dev2Id: Long = 0
    protected var analystId: Long = 0

    @BeforeEach
    fun resetState() {
        requestRepository.deleteAll()
        accountRepository.deleteAll()
        llm.reset()

        val dev1 = accountService.createAccount("dev1", "developer")
        dev1Token = dev1.token
        dev1Id = dev1.id

        val dev2 = accountService.createAccount("dev2", "developer")
        dev2Token = dev2.token
        dev2Id = dev2.id

        val analyst = accountService.createAccount("analyst1", "analyst")
        analystToken = analyst.token
        analystId = analyst.id
    }

    protected fun performPost(path: String, token: String?, body: String): ResultActions {
        val builder = MockMvcRequestBuilders.post(path)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
        if (token != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer $token")
        }
        return mockMvc.perform(builder)
    }

    protected fun performGet(
        path: String,
        token: String?,
        params: Map<String, String> = emptyMap()
    ): ResultActions {
        val builder = MockMvcRequestBuilders.get(path)
        params.forEach { (name, value) -> builder.queryParam(name, value) }
        if (token != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer $token")
        }
        return mockMvc.perform(builder)
    }

    protected fun performDelete(path: String, token: String?): ResultActions {
        val builder = MockMvcRequestBuilders.delete(path)
        if (token != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer $token")
        }
        return mockMvc.perform(builder)
    }

    protected fun tree(result: ResultActions): JsonNode =
        objectMapper.readTree(result.andReturn().response.contentAsString)

    protected fun body(result: ResultActions): String =
        result.andReturn().response.contentAsString

    protected fun status(result: ResultActions): Int =
        result.andReturn().response.status

    protected fun assertError(result: ResultActions, expectedStatus: Int, expectedCode: String) {
        val response = result.andReturn().response
        assertEquals(expectedStatus, response.status, response.contentAsString)
        assertEquals(expectedCode, tree(result).get("error").get("code").asText())
    }

    protected fun dumpTable(table: String): String =
        jdbcTemplate.queryForList("SELECT * FROM $table").joinToString("\n") { it.toString() }
}
