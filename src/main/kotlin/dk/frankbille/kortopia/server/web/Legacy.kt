package dk.frankbille.kortopia.server.web

import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.ProblemResponse
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import tools.jackson.databind.ObjectMapper

// The old style, until the last feature that uses it has got exceptions of its own.

open class ApiException(status: HttpStatus, val code: String, detail: String, headers: Map<String, String> = emptyMap()) :
    ErrorCodeException(detail, ErrorCode.entries.first { it.code == code }, status, headers)

fun invalid(detail: String) = ApiException(HttpStatus.BAD_REQUEST, "invalid", detail)

fun notFound(detail: String) = ApiException(HttpStatus.NOT_FOUND, "not_found", detail)

fun HttpServletResponse.problem(json: ObjectMapper, status: HttpStatus, code: String, detail: String) {
    if (isCommitted) return
    this.status = status.value()
    contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
    json.writeValue(outputStream, ProblemResponse(status.value(), code, detail))
}
