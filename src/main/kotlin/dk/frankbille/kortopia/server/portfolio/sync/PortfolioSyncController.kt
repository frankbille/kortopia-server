package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/portfolio")
class PortfolioSyncController(
    private val portfolioSyncService: PortfolioSyncService,
) {

    @PostMapping("/sync")
    fun sync(
        @RequestBody input: PortfolioSyncInput,
        @AuthenticationPrincipal me: SignedInUser,
    ): PortfolioSyncResponse = PortfolioSyncResponse(portfolioSyncService.sync(me.userId, input))
}
