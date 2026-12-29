package dk.frankbille.kortopia.server.exceptions

import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/** Answers with a problem from places that [ExceptionHandlers] doesn't reach, such as filters. */
@Component
class ProblemWriter(
    private val objectMapper: ObjectMapper,
) {

    fun write(
        response: HttpServletResponse,
        status: HttpStatus,
        errorCode: ErrorCode,
        detail: String,
    ) {
        if (response.isCommitted) {
            return
        }
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
        objectMapper.writeValue(response.outputStream, ProblemResponse(status.value(), errorCode.code, detail))
    }
}
