package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute

/** What `layout.html` needs on every page. */
@ControllerAdvice(basePackageClasses = [MenuItem::class])
class Frame {

    @ModelAttribute("me")
    fun findAdministrator(
        @AuthenticationPrincipal administrator: BackofficeAdministrator?,
    ): BackofficeAdministrator? = administrator

    @ModelAttribute("style")
    fun findStyleAddress(): String = Style.address

    @ModelAttribute("format")
    fun provideFormat(): Format = Format

    @ModelAttribute("to")
    fun providePageAddresses(): PageAddresses = PageAddresses

    @ModelAttribute("menu")
    fun buildMenu(request: HttpServletRequest): List<MenuEntry> {
        val path = request.requestURI.trimEnd('/')
        return MENU.map { MenuEntry(it.address, it.title, it.isHere(path)) }
    }
}
