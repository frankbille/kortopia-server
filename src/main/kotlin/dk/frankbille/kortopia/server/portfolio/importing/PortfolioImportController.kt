package dk.frankbille.kortopia.server.portfolio.importing

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/portfolio")
class PortfolioImportController(
    private val portfolioImportService: PortfolioImportService,
) {

    @PostMapping("/import")
    fun importPortfolio(
        @RequestBody input: PortfolioImportInput,
        @AuthenticationPrincipal me: SignedInUser,
    ): PortfolioImportResponse = PortfolioImportResponse(portfolioImportService.importCopies(me.userId, input))
}
