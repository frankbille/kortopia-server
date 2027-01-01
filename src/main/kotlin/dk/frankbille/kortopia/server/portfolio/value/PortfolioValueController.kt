package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/portfolio")
class PortfolioValueController(
    private val portfolioValueFeedService: PortfolioValueFeedService,
) {

    @GetMapping("/values")
    fun getValues(
        @RequestParam cursor: String?,
        @RequestParam limit: Int?,
        @RequestParam(defaultValue = "false") graded: Boolean,
        @AuthenticationPrincipal me: SignedInUser,
    ): PortfolioValuesResponse =
        PortfolioValuesResponse(portfolioValueFeedService.findChanges(me.userId, cursor, limit, graded))
}
