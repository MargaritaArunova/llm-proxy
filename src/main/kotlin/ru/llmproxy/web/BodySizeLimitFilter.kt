package ru.llmproxy.web

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import ru.llmproxy.api.ApiError
import ru.llmproxy.api.ApiErrorResponse
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class BodySizeLimitFilter(
    private val objectMapper: ObjectMapper
) : OncePerRequestFilter() {

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        val method = request.method
        if (method != "POST" && method != "PUT" && method != "PATCH") {
            return true
        }
        return request.contentType?.lowercase()?.startsWith("application/json") != true
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val body = readLimited(request.inputStream)
        if (body.size > MAX_BODY_BYTES) {
            val bytes = objectMapper.writeValueAsBytes(
                ApiErrorResponse(ApiError("payload_too_large", "Request body is too large"))
            )
            response.status = HttpStatus.PAYLOAD_TOO_LARGE.value()
            response.contentType = MediaType.APPLICATION_JSON_VALUE
            response.characterEncoding = Charsets.UTF_8.name()
            response.setContentLength(bytes.size)
            response.outputStream.write(bytes)
            return
        }
        filterChain.doFilter(CachedBodyRequest(request, body), response)
    }

    private fun readLimited(input: ServletInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) {
                break
            }
            out.write(buffer, 0, read)
            if (out.size() > MAX_BODY_BYTES) {
                break
            }
        }
        return out.toByteArray()
    }

    private class CachedBodyRequest(
        request: HttpServletRequest,
        private val body: ByteArray
    ) : HttpServletRequestWrapper(request) {

        override fun getInputStream(): ServletInputStream {
            val source = ByteArrayInputStream(body)
            return object : ServletInputStream() {
                override fun read(): Int = source.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = source.read(b, off, len)
                override fun isFinished(): Boolean = source.available() == 0
                override fun isReady(): Boolean = true
                override fun setReadListener(listener: ReadListener?) = Unit
            }
        }

        override fun getReader(): BufferedReader =
            BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))

        override fun getContentLength(): Int = body.size
        override fun getContentLengthLong(): Long = body.size.toLong()
    }

    companion object {
        const val MAX_BODY_BYTES = 65_536
    }
}
