package ru.llmproxy.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor
import ru.llmproxy.api.ApiException
import ru.llmproxy.repository.AccountRepository

const val ACCOUNT_ATTRIBUTE = "authAccount"

@Component
class AuthInterceptor(
    private val accountRepository: AccountRepository
) : HandlerInterceptor {

    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION)
        if (header == null || !header.startsWith("Bearer ")) {
            throw ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication required")
        }
        val token = header.removePrefix("Bearer ").trim()
        if (token.isEmpty()) {
            throw ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication required")
        }
        val account = accountRepository.findByTokenHash(Tokens.sha256Hex(token))
            ?: throw ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Invalid token")
        if (!account.active) {
            throw ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Account is disabled")
        }

        val handlerMethod = handler as? HandlerMethod
        val requiredRole = handlerMethod?.let {
            it.getMethodAnnotation(RequireRole::class.java)
                ?: AnnotatedElementUtils.findMergedAnnotation(it.beanType, RequireRole::class.java)
        }
        if (requiredRole != null && account.role != requiredRole.value) {
            throw ApiException(HttpStatus.FORBIDDEN, "forbidden", "Insufficient role")
        }

        request.setAttribute(ACCOUNT_ATTRIBUTE, account)
        return true
    }
}
