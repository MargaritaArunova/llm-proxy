package ru.llmproxy.web

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.llmproxy.api.ApiException
import ru.llmproxy.api.ProfileResponse
import ru.llmproxy.security.RequireRole
import ru.llmproxy.service.ProfileService
import java.time.LocalDate
import java.time.format.DateTimeParseException

@RestController
class ProfileController(
    private val profileService: ProfileService
) {
    private val idPattern = Regex("[0-9]{1,18}")

    @GetMapping("/api/v1/profile/{developerId}")
    @RequireRole("analyst")
    fun profile(
        @PathVariable developerId: String,
        @RequestParam(name = "date_from", required = false) dateFrom: String?,
        @RequestParam(name = "date_to", required = false) dateTo: String?
    ): ProfileResponse {
        if (!idPattern.matches(developerId)) {
            throw ApiException(HttpStatus.BAD_REQUEST, "invalid_developer_id", "developer_id must be a positive integer")
        }
        return profileService.profile(developerId.toLong(), parseDate(dateFrom), parseDate(dateTo))
    }

    private fun parseDate(value: String?): LocalDate? {
        if (value == null) {
            return null
        }
        return try {
            LocalDate.parse(value)
        } catch (_: DateTimeParseException) {
            throw ApiException(HttpStatus.BAD_REQUEST, "invalid_date", "Dates must use YYYY-MM-DD format")
        }
    }
}
