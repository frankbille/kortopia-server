package dk.frankbille.kortopia.server.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import tools.jackson.databind.ObjectMapper
import java.io.IOException

/** An answer to the caller. [code] is part of the contract; [detail] is for people, and never has secrets or other people's data. */
class ApiException(
    val status: HttpStatus,
    val code: String,
    val detail: String,
    val headers: Map<String, String> = emptyMap(),
) : RuntimeException("$code: $detail")

fun invalid(detail: String) = ApiException(HttpStatus.BAD_REQUEST, "invalid", detail)

fun notFound(detail: String) = ApiException(HttpStatus.NOT_FOUND, "not_found", detail)

data class Problem(val status: Int, val code: String, val detail: String)

/** Writes a problem from places that Spring's own handling doesn't reach, such as filters. */
fun HttpServletResponse.problem(json: ObjectMapper, status: HttpStatus, code: String, detail: String) {
    if (isCommitted) return
    this.status = status.value()
    contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
    json.writeValue(outputStream, Problem(status.value(), code, detail))
}

@RestControllerAdvice
@Order // after the one for the backoffice
class Errors : ResponseEntityExceptionHandler() {
    @ExceptionHandler(ApiException::class)
    fun api(error: ApiException): ResponseEntity<Any> {
        val headers = HttpHeaders()
        error.headers.forEach(headers::set)
        return answer(error.status, error.code, error.detail, headers)
    }

    @ExceptionHandler(TooLarge::class)
    fun tooLarge(error: TooLarge): ResponseEntity<Any> =
        answer(HttpStatus.CONTENT_TOO_LARGE, "too_large", "At most ${error.limit / 1024} KB is allowed here")

    /** The caller went away, or something we didn't think of. What was asked isn't logged: it may be personal. */
    @ExceptionHandler(Exception::class)
    fun other(error: Exception, request: HttpServletRequest): ResponseEntity<Any>? {
        if (generateSequence<Throwable>(error) { it.cause }.any { it is TooLarge }) {
            return tooLarge(generateSequence<Throwable>(error) { it.cause }.filterIsInstance<TooLarge>().first())
        }
        if (error is IOException) return null
        log.error("{} {} failed", request.method, request.route(), error)
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, "failed", "Something went wrong on the server")
    }

    /** Spring's own refusals: wrong method, wrong type, input that can't be read... */
    override fun handleExceptionInternal(
        ex: Exception, body: Any?, headers: HttpHeaders, statusCode: HttpStatusCode, request: WebRequest,
    ): ResponseEntity<Any>? {
        generateSequence<Throwable>(ex) { it.cause }.filterIsInstance<TooLarge>().firstOrNull()?.let { return tooLarge(it) }
        if (ex is MaxUploadSizeExceededException) return answer(HttpStatus.CONTENT_TOO_LARGE, "too_large", "Too many or too large files")
        val status = HttpStatus.valueOf(statusCode.value())
        return when {
            status == HttpStatus.NOT_FOUND -> answer(status, "not_found", "There is nothing here", headers)
            status == HttpStatus.METHOD_NOT_ALLOWED -> answer(status, "method_not_allowed", "Not possible with this method", headers)
            status.is4xxClientError -> answer(status, "invalid", "The request doesn't follow the contract", headers)
            else -> answer(status, "failed", "Something went wrong on the server", headers)
        }
    }

    private fun answer(status: HttpStatus, code: String, detail: String, headers: HttpHeaders = HttpHeaders()): ResponseEntity<Any> =
        ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(Problem(status.value(), code, detail))

    private companion object {
        val log = LoggerFactory.getLogger(Errors::class.java)!!
    }
}
