package dk.frankbille.kortopia.server.exceptions

import dk.frankbille.kortopia.server.web.RequestTooLargeException
import dk.frankbille.kortopia.server.web.route
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import java.io.IOException

private const val BYTES_IN_A_KILOBYTE = 1024
private const val DETAIL_OF_A_FAILURE = "Something went wrong on the server"

/** The only place where an exception becomes an answer of the API. The backoffice has pages for the same. */
@RestControllerAdvice
@Order // after the one for the backoffice
class ExceptionHandlers : ResponseEntityExceptionHandler() {

    @ExceptionHandler(ErrorCodeException::class)
    fun handleErrorCodeException(exception: ErrorCodeException): ResponseEntity<Any> {
        val headers = HttpHeaders()
        exception.headers.forEach(headers::set)
        return answer(exception.status, exception.errorCode, exception.detail, headers)
    }

    @ExceptionHandler(RequestTooLargeException::class)
    fun handleRequestTooLargeException(exception: RequestTooLargeException): ResponseEntity<Any> =
        answer(
            HttpStatus.CONTENT_TOO_LARGE,
            ErrorCode.TOO_LARGE,
            "At most ${exception.limit / BYTES_IN_A_KILOBYTE} KB is allowed here",
        )

    /** The caller went away, or something we didn't think of. What was asked isn't logged: it may be personal. */
    @ExceptionHandler(Exception::class)
    fun handleAnythingElse(
        exception: Exception,
        request: HttpServletRequest,
    ): ResponseEntity<Any>? {
        exception.findCause<RequestTooLargeException>()?.let { return handleRequestTooLargeException(it) }
        if (exception is IOException) {
            return null
        }
        log.error("{} {} failed", request.method, request.route(), exception)
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.FAILED, DETAIL_OF_A_FAILURE)
    }

    override fun handleMethodArgumentNotValid(
        ex: MethodArgumentNotValidException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? = answer(HttpStatus.BAD_REQUEST, ErrorCode.INVALID, ex.firstMessage(), headers)

    override fun handleHandlerMethodValidationException(
        ex: HandlerMethodValidationException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? = answer(HttpStatus.BAD_REQUEST, ErrorCode.INVALID, ex.firstMessage(), headers)

    /** Spring's own refusals: a wrong method, a wrong type, input that can't be read... */
    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        ex.findCause<RequestTooLargeException>()?.let { return handleRequestTooLargeException(it) }
        if (ex is MaxUploadSizeExceededException) {
            return answer(HttpStatus.CONTENT_TOO_LARGE, ErrorCode.TOO_LARGE, "Too many or too large files")
        }
        val status = HttpStatus.valueOf(statusCode.value())
        return when {
            status == HttpStatus.NOT_FOUND ->
                answer(status, ErrorCode.NOT_FOUND, "There is nothing here", headers)

            status == HttpStatus.METHOD_NOT_ALLOWED ->
                answer(status, ErrorCode.METHOD_NOT_ALLOWED, "Not possible with this method", headers)

            status.is4xxClientError ->
                answer(status, ErrorCode.INVALID, "The request doesn't follow the contract", headers)

            else -> answer(status, ErrorCode.FAILED, DETAIL_OF_A_FAILURE, headers)
        }
    }

    private inline fun <reified T : Throwable> Throwable.findCause(): T? =
        generateSequence(this) { it.cause }
            .filterIsInstance<T>()
            .firstOrNull()

    private fun answer(
        status: HttpStatus,
        errorCode: ErrorCode,
        detail: String,
        headers: HttpHeaders = HttpHeaders(),
    ): ResponseEntity<Any> =
        ResponseEntity
            .status(status)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(ProblemResponse(status.value(), errorCode.code, detail))

    private companion object {

        val log = LoggerFactory.getLogger(ExceptionHandlers::class.java)!!
    }
}
