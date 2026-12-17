package ru.llmproxy.repository

import org.springframework.data.jpa.repository.JpaRepository
import ru.llmproxy.domain.AccountEntity

interface AccountRepository : JpaRepository<AccountEntity, Long> {
    fun findByTokenHash(tokenHash: String): AccountEntity?
    fun findByLogin(login: String): AccountEntity?
}
