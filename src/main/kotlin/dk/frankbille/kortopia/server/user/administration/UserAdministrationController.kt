package dk.frankbille.kortopia.server.user.administration

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** An administrator can't see anybody's portfolio. */
@RestController
@RequestMapping("/api/v1/admin/users")
class UserAdministrationController(
    private val userAdministrationService: UserAdministrationService,
) {

    @GetMapping
    fun getUsers(): UsersResponse =
        UsersResponse(
            userAdministrationService
                .findUsers()
                .map(::UserResponse),
        )

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun createUser(
        @RequestBody input: CreateUserInput,
        @AuthenticationPrincipal administrator: SignedInUser,
    ): UserResponse = UserResponse(userAdministrationService.createUser(administrator, input))

    @PatchMapping("/{user}")
    fun changeUser(
        @PathVariable("user") userId: String,
        @RequestBody input: ChangeUserInput,
        @AuthenticationPrincipal administrator: SignedInUser,
    ): UserResponse = UserResponse(userAdministrationService.changeUser(administrator, userId, input))

    @DeleteMapping("/{user}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteUser(
        @PathVariable("user") userId: String,
        @AuthenticationPrincipal administrator: SignedInUser,
    ) = userAdministrationService.deleteUser(administrator, userId)

    @DeleteMapping("/{user}/identities")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun forgetIdentities(
        @PathVariable("user") userId: String,
        @AuthenticationPrincipal administrator: SignedInUser,
    ) = userAdministrationService.forgetIdentities(administrator, userId)
}
