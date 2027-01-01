package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/portfolio")
class GradedPriceController(
    private val gradedPriceFeedService: GradedPriceFeedService,
) {

    @GetMapping("/graded-prices")
    fun getGradedPrices(
        @RequestParam cursor: String?,
        @RequestParam limit: Int?,
        @AuthenticationPrincipal me: SignedInUser,
    ): GradedPriceChangesResponse =
        GradedPriceChangesResponse(gradedPriceFeedService.findChanges(me.userId, cursor, limit))
}
