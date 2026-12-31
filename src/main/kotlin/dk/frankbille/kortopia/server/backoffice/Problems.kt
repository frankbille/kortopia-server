package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.firstMessage
import dk.frankbille.kortopia.server.security.BackofficeRefusal
import dk.frankbille.kortopia.server.web.route
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.ConstraintViolationException
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.ModelAndView
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine
import java.io.IOException
import java.util.Locale

/** What went wrong, as a page. The API has [dk.frankbille.kortopia.server.web.ExceptionHandlers]. */
@ControllerAdvice(basePackageClasses = [MenuItem::class])
@Order(Ordered.HIGHEST_PRECEDENCE)
class Problems(
    private val templateEngine: SpringTemplateEngine,
) : BackofficeRefusal {

    @ExceptionHandler(ConstraintViolationException::class)
    fun showInvalidInput(exception: ConstraintViolationException): ModelAndView =
        buildPage(HttpStatus.BAD_REQUEST, exception.firstMessage())

    @ExceptionHandler(ErrorCodeException::class)
    fun showKnownError(
        exception: ErrorCodeException,
        response: HttpServletResponse,
    ): ModelAndView {
        exception.headers.forEach(response::setHeader)
        return buildPage(exception.status, exception.detail)
    }

    /** A hand-made form or address: a number that isn't one. Spring doesn't mark this as a client fault by itself. */
    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun showTypeMismatch(exception: MethodArgumentTypeMismatchException): ModelAndView =
        buildPage(HttpStatus.BAD_REQUEST, "This page can't be shown like that")

    @ExceptionHandler(Exception::class)
    fun showOtherError(
        exception: Exception,
        request: HttpServletRequest,
    ): ModelAndView? {
        if (exception is IOException) {
            return null // the reader went away
        }
        val status =
            (exception as? ErrorResponse)?.let { HttpStatus.resolve(it.statusCode.value()) }
                ?: HttpStatus.INTERNAL_SERVER_ERROR
        if (status.is4xxClientError) {
            return buildPage(status, "This page can't be shown like that")
        }
        log.error("{} {} failed", request.method, request.route(), exception)
        return buildPage(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on the server. Its log says more")
    }

    /** A form without the right token: from another site, or from before signing in again. */
    override fun write(response: HttpServletResponse) {
        if (response.isCommitted) {
            return
        }
        val detail =
            "Nothing was changed: the page was too old, or the request came from another site. " +
                "Open the page again and try once more"
        val html = templateEngine.process("backoffice/problem", Context(Locale.ENGLISH, buildModel(detail)))
        response.status = HttpStatus.FORBIDDEN.value()
        response.contentType = "text/html;charset=UTF-8"
        response.outputStream.write(html.toByteArray())
    }

    private fun buildPage(
        status: HttpStatus,
        detail: String,
    ): ModelAndView = ModelAndView("backoffice/problem", buildModel(detail), status)

    private fun buildModel(detail: String) = mapOf("detail" to detail, "style" to Style.address)

    private companion object {

        val log = LoggerFactory.getLogger(Problems::class.java)!!
    }
}
