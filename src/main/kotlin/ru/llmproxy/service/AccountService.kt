package ru.llmproxy.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.llmproxy.domain.AccountEntity
import ru.llmproxy.repository.AccountRepository
import ru.llmproxy.security.Tokens
import java.time.OffsetDateTime
import java.time.ZoneOffset

data class CreatedAccount(
    val id: Long,
    val login: String,
    val role: String,
    val token: String
)

@Service
class AccountService(
    private val accountRepository: AccountRepository
) {
    private val loginPattern = Regex("[A-Za-z0-9._-]{1,50}")

    @Transactional
    fun createAccount(login: String, role: String): CreatedAccount {
        require(loginPattern.matches(login)) { "login must match [A-Za-z0-9._-]{1,50}" }
        require(role == "developer" || role == "analyst") { "role must be developer or analyst" }
        if (accountRepository.findByLogin(login) != null) {
            throw IllegalArgumentException("login already exists")
        }
        val token = Tokens.generate()
        val saved = accountRepository.save(
            AccountEntity(
                login = login,
                role = role,
                tokenHash = Tokens.sha256Hex(token),
                active = true,
                createdAt = OffsetDateTime.now(ZoneOffset.UTC)
            )
        )
        return CreatedAccount(saved.id!!, saved.login, saved.role, token)
    }
}
