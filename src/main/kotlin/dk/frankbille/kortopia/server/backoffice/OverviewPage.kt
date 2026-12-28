package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.users.BACKOFFICE
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping

@Controller
class OverviewPage {
    @GetMapping(BACKOFFICE, "$BACKOFFICE/")
    fun overview() = "backoffice/overview"
}
