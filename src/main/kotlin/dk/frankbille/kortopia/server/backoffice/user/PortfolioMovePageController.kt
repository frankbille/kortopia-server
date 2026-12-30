package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.backoffice.Notice
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.portfolio.move.PortfolioMoveService
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import java.time.Clock

/** Moves a portfolio to another user: who is to have it, what will happen, and then it is done. */
@Controller
@RequestMapping("$BACKOFFICE/users/{id}/move")
class PortfolioMovePageController(
    private val userPageService: UserPageService,
    private val userService: UserService,
    private val portfolioMoveService: PortfolioMoveService,
    private val clock: Clock,
) {

    @GetMapping
    fun chooseReceiver(
        @PathVariable("id") fromUserId: String,
        request: HttpServletRequest,
    ): ModelAndView {
        val paging = Paging.of(request, userService.countUsers())
        val page =
            ChooseReceiverPage(
                from = userPageService.describeOwner(fromUserId),
                people = userPageService.findOwners(paging.toPageable()),
                paging = paging,
                now = clock.millis(),
            )
        return ModelAndView("backoffice/portfolio-move-to", "page", page)
    }

    @GetMapping(params = ["to"])
    fun askToMove(
        @PathVariable("id") fromUserId: String,
        @RequestParam("to") toUserId: String,
    ): ModelAndView = buildMovePage(fromUserId, toUserId, isWrongName = false)

    /** @param name of the user who is to have the cards: that is what was chosen, and what could be wrong */
    @PostMapping
    fun movePortfolio(
        @PathVariable("id") fromUserId: String,
        @RequestParam("to") toUserId: String,
        @RequestParam name: String?,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): Any {
        val receiver = userService.getUser(toUserId)
        if (name == null || User.keyOf(name) != User.keyOf(receiver.username)) {
            return buildMovePage(fromUserId, toUserId, isWrongName = true)
        }
        portfolioMoveService.movePortfolio(administrator, fromUserId, toUserId)
        // From there it can be moved back.
        return Notice.PORTFOLIO_MOVED.redirectTo(PageAddresses.user(toUserId))
    }

    private fun buildMovePage(
        fromUserId: String,
        toUserId: String,
        isWrongName: Boolean,
    ): ModelAndView {
        val page =
            MovePortfolioPage(
                from = userPageService.describeOwner(fromUserId),
                to = userPageService.describeOwner(toUserId),
                reasonNotToMove = portfolioMoveService.findReasonNotToMove(fromUserId, toUserId),
                isWrongName = isWrongName,
            )
        val view = ModelAndView("backoffice/portfolio-move", "page", page)
        if (isWrongName) {
            view.status = HttpStatus.BAD_REQUEST
        }
        return view
    }
}
