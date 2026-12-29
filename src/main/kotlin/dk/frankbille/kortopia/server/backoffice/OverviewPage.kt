package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.session.BACKOFFICE
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping

@Controller
class OverviewPage(private val server: ServerStatus) {
    @GetMapping(BACKOFFICE, "$BACKOFFICE/")
    fun overview(model: Model): String {
        model.addAttribute("status", server.look())
        return "backoffice/overview"
    }
}
