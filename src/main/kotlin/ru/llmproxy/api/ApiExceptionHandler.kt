package ru.llmproxy.api

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.NoHandlerFoundException
import org.springframework.web.servlet.resource.NoResourceFoundException
import com.fasterxml.jackson.databind.exc.MismatchedInputException
import org.slf4j.LoggerFactory

@RestControllerAdvice
class ApiExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ApiException::class)
    fun handleApiException(e: ApiException): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(e.status)
            .body(ApiErrorResponse(ApiError(e.code, e.message ?: e.code), e.requestId))

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.UNPROCESSABLE_ENTITY, "validation_error", "Request validation failed")

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleUnreadable(e: HttpMessageNotReadableException): ResponseEntity<ApiErrorResponse> {
        val cause = e.mostSpecificCause
        return if (cause is MismatchedInputException && cause.path.isNotEmpty()) {
            response(HttpStatus.UNPROCESSABLE_ENTITY, "validation_error", "Request validation failed")
        } else {
            response(HttpStatus.BAD_REQUEST, "invalid_json", "Malformed JSON body")
        }
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun handleMethodNotAllowed(): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.METHOD_NOT_ALLOWED, "method_not_allowed", "Method not allowed")

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun handleUnsupportedMediaType(): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_media_type", "Content-Type must be application/json")

    @ExceptionHandler(NoHandlerFoundException::class, NoResourceFoundException::class)
    fun handleNotFound(): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.NOT_FOUND, "not_found", "Resource not found")

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(e: Exception): ResponseEntity<ApiErrorResponse> {
        log.error("Unexpected API error: {}", e.javaClass.simpleName)
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "Internal server error")
    }

    private fun response(status: HttpStatus, code: String, message: String): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(status).body(ApiErrorResponse(ApiError(code, message)))
}
