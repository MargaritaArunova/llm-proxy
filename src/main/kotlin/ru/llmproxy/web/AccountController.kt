package ru.llmproxy.web

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RestController
import ru.llmproxy.api.MeResponse
import ru.llmproxy.domain.AccountEntity
import ru.llmproxy.security.ACCOUNT_ATTRIBUTE

@RestController
class AccountController {
    @GetMapping("/api/v1/me")
    fun me(@RequestAttribute(ACCOUNT_ATTRIBUTE) account: AccountEntity): MeResponse =
        MeResponse(account.id!!, account.login, account.role)
}
