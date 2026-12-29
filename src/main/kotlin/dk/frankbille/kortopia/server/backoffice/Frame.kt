package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.firstMessage
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.security.BackofficeRefusal
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.web.notFound
import dk.frankbille.kortopia.server.web.route
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.ConstraintViolationException
import java.io.IOException
import java.util.Locale
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.core.io.ClassPathResource
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.servlet.ModelAndView
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine

/** A page in the menu. A page below it, such as one set below all sets, counts as the same place. */
data class MenuItem(val address: String, val title: String) {
    fun isHere(path: String) = path == address || (address != BACKOFFICE && path.startsWith("$address/"))
}

/** All pages in the menu, in order. A new page is added here. */
val MENU = listOf(
    MenuItem(BACKOFFICE, "Overview"), MenuItem("$BACKOFFICE/cards", "Cards"), MenuItem("$BACKOFFICE/missing", "Missing"), MenuItem("$BACKOFFICE/prices", "Prices"),
    MenuItem("$BACKOFFICE/users", "Users"), MenuItem("$BACKOFFICE/keys", "Sync keys"), MenuItem("$BACKOFFICE/deliveries", "Deliveries"), MenuItem("$BACKOFFICE/maintenance", "Maintenance"),
)

/** Our own style, the only file the pages use. The checksum in its address makes the browser fetch it again when it is another. */
object Style {
    val content: ByteArray = ClassPathResource("backoffice/style.css").inputStream.use { it.readBytes() }
    val version = Keys.hash(String(content)).take(12)
    val address = "$BACKOFFICE/style.css?v=$version"
}

data class MenuEntry(val address: String, val title: String, val here: Boolean)

/** What `layout.html` needs on every page. */
@ControllerAdvice(basePackageClasses = [MenuItem::class])
class Frame {
    @ModelAttribute("me")
    fun me(@AuthenticationPrincipal me: BackofficeAdministrator?) = me

    @ModelAttribute("style")
    fun style() = Style.address

    @ModelAttribute("format")
    fun format() = Format

    @ModelAttribute("to")
    fun to() = To

    @ModelAttribute("menu")
    fun menu(request: HttpServletRequest) = MENU.map { MenuEntry(it.address, it.title, it.isHere(request.requestURI.trimEnd('/'))) }
}

/** What went wrong, as a page. The API has [dk.frankbille.kortopia.server.web.Errors]. */
@ControllerAdvice(basePackageClasses = [MenuItem::class])
@Order(Ordered.HIGHEST_PRECEDENCE)
class Problems(private val engine: SpringTemplateEngine) : BackofficeRefusal {
    @ExceptionHandler(ConstraintViolationException::class)
    fun invalid(error: ConstraintViolationException): ModelAndView = page(HttpStatus.BAD_REQUEST, error.firstMessage())

    @ExceptionHandler(ErrorCodeException::class)
    fun known(error: ErrorCodeException, response: HttpServletResponse): ModelAndView {
        error.headers.forEach(response::setHeader)
        return page(error.status, error.detail)
    }

    @ExceptionHandler(Exception::class)
    fun other(error: Exception, request: HttpServletRequest): ModelAndView? {
        if (error is IOException) return null // the reader went away
        val status = (error as? ErrorResponse)?.let { HttpStatus.resolve(it.statusCode.value()) } ?: HttpStatus.INTERNAL_SERVER_ERROR
        if (status.is4xxClientError) return page(status, "This page can't be shown like that")
        log.error("{} {} failed", request.method, request.route(), error)
        return page(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on the server. Its log says more")
    }

    private fun page(status: HttpStatus, detail: String) = ModelAndView("backoffice/problem", model(detail), status)

    private fun model(detail: String) = mapOf("detail" to detail, "style" to Style.address)

    /** A form without the right token: from another site, or from before signing in again. */
    override fun write(response: HttpServletResponse) {
        if (response.isCommitted) return
        val detail = "Nothing was changed: the page was too old, or the request came from another site. Open the page again and try once more"
        val html = engine.process("backoffice/problem", Context(Locale.ENGLISH, model(detail)))
        response.status = HttpStatus.FORBIDDEN.value()
        response.contentType = "text/html;charset=UTF-8"
        response.outputStream.write(html.toByteArray())
    }

    private companion object {
        val log = LoggerFactory.getLogger(Problems::class.java)!!
    }
}

@Controller
@RequestMapping(BACKOFFICE)
class FramePages {
    @GetMapping("/style.css")
    fun style(): ResponseEntity<ByteArray> = ResponseEntity.ok().header("Content-Type", "text/css;charset=UTF-8")
        .header("Cache-Control", "public, max-age=31536000, immutable").body(Style.content)

    /** Everything under the backoffice that isn't a page. */
    @RequestMapping("/**")
    fun nothing(): Unit = throw notFound("There is no such page")
}
