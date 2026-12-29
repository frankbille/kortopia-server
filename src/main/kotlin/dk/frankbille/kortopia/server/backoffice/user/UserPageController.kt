package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.backoffice.Notice
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import dk.frankbille.kortopia.server.user.administration.UserAdministrationService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import java.time.Clock

/**
 * Users, and what can be done with them. What must not be done is said in [UserAdministrationService], and nothing is
 * changed here without it.
 */
@Controller
@RequestMapping("$BACKOFFICE/users")
class UserPageController(
    private val userPageService: UserPageService,
    private val userService: UserService,
    private val userAdministrationService: UserAdministrationService,
    private val clock: Clock,
) {

    @GetMapping
    fun showUsers(
        @RequestParam done: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val paging = Paging.of(request, userService.countUsers())
        val page =
            UsersPage(
                people = userPageService.findPeople(paging.toPageable()),
                paging = paging,
                outsiders = userPageService.findOutsiders(),
                now = clock.millis(),
                notice = Notice.findText(done),
            )
        return ModelAndView("backoffice/users", "page", page)
    }

    @GetMapping("/{id}")
    fun showUser(
        @PathVariable("id") userId: String,
        @RequestParam done: String?,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ModelAndView {
        val about = findAboutUser(userId, administrator)
        val page =
            UserPage(
                about = about,
                ways = userPageService.describeWaysToSignIn(about.user),
                devices = userPageService.findDevices(userId),
                notice = Notice.findText(done),
            )
        return ModelAndView("backoffice/user", "page", page)
    }

    @PostMapping("/{id}/turn-off")
    fun turnOff(
        @PathVariable("id") userId: String,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ResponseEntity<Unit> {
        userAdministrationService.changeUser(administrator, userId, ChangeUserInput(disabled = true))
        return Notice.TURNED_OFF.redirectTo(PageAddresses.user(userId))
    }

    @PostMapping("/{id}/turn-on")
    fun turnOn(
        @PathVariable("id") userId: String,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ResponseEntity<Unit> {
        userAdministrationService.changeUser(administrator, userId, ChangeUserInput(disabled = false))
        return Notice.TURNED_ON.redirectTo(PageAddresses.user(userId))
    }

    /** @param sessionId in the form and not in the address, which others may keep */
    @PostMapping("/{id}/sign-out-device")
    fun signOutDevice(
        @PathVariable("id") userId: String,
        @RequestParam("session") sessionId: String,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ResponseEntity<Unit> {
        userAdministrationService.signOut(administrator, userId, sessionId)
        return Notice.DEVICE_SIGNED_OUT.redirectTo(PageAddresses.user(userId))
    }

    @PostMapping("/{id}/sign-out")
    fun signOutEverywhere(
        @PathVariable("id") userId: String,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ResponseEntity<Unit> {
        userAdministrationService.signOutEverywhere(administrator, userId)
        return Notice.SIGNED_OUT.redirectTo(PageAddresses.user(userId))
    }

    @GetMapping("/{id}/delete")
    fun askToDelete(
        @PathVariable("id") userId: String,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ModelAndView = buildDeletePage(userId, administrator, isWrongName = false)

    @PostMapping("/{id}/delete")
    fun deleteUser(
        @PathVariable("id") userId: String,
        @RequestParam name: String?,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): Any {
        val user = userService.getUser(userId)
        if (name == null || User.keyOf(name) != User.keyOf(user.username)) {
            return buildDeletePage(userId, administrator, isWrongName = true)
        }
        userAdministrationService.deleteUser(administrator, userId)
        return Notice.DELETED.redirectTo(PageAddresses.USERS)
    }

    private fun buildDeletePage(
        userId: String,
        administrator: BackofficeAdministrator,
        isWrongName: Boolean,
    ): ModelAndView {
        val page =
            DeleteUserPage(
                about = findAboutUser(userId, administrator),
                isGroupDeciding = userPageService.isGroupDeciding(),
                isSignUpOpen = userPageService.isSignUpOpen(),
                isWrongName = isWrongName,
            )
        val view = ModelAndView("backoffice/user-delete", "page", page)
        if (isWrongName) {
            view.status = HttpStatus.BAD_REQUEST
        }
        return view
    }

    private fun findAboutUser(
        userId: String,
        administrator: BackofficeAdministrator,
    ): AboutUser {
        val user = userService.getUser(userId)
        val person = userPageService.describePerson(user)
        val portfolio = userPageService.findPortfolioNumbers(userId)
        val isThemselves = userAdministrationService.isOwnUser(administrator, user)
        val reasonToKeep =
            if (isThemselves) {
                "This is you, and nobody can turn off or delete themselves"
            } else {
                userService.findReasonToKeep(user)
            }
        return AboutUser(
            user = SignInFacts(user),
            person = person,
            portfolio = portfolio,
            isThemselves = isThemselves,
            reasonToKeep = reasonToKeep,
            now = clock.millis(),
        )
    }
}
