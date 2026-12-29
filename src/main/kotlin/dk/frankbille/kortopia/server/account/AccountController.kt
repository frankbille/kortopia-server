package dk.frankbille.kortopia.server.account

import dk.frankbille.kortopia.server.session.SignedInUser
import dk.frankbille.kortopia.server.web.bearerKey
import dk.frankbille.kortopia.server.web.clientAddress
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/me")
class AccountController(
    private val accountService: AccountService,
) {

    @GetMapping
    fun getAccount(
        @AuthenticationPrincipal signedInUser: SignedInUser,
    ): AccountResponse = AccountResponse(accountService.getAccount(signedInUser))

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun changePassword(
        @RequestBody input: ChangePasswordInput,
        @AuthenticationPrincipal signedInUser: SignedInUser,
    ) = accountService.changePassword(signedInUser, input)

    @GetMapping("/sessions")
    fun getSessions(
        @AuthenticationPrincipal signedInUser: SignedInUser,
    ): SessionsResponse =
        SessionsResponse(
            accountService
                .findSessions(signedInUser)
                .map { SessionResponse(it, signedInUser.sessionId) },
        )

    @DeleteMapping("/sessions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun endOtherSessions(
        @AuthenticationPrincipal signedInUser: SignedInUser,
    ) = accountService.endOtherSessions(signedInUser)

    @DeleteMapping("/sessions/{session}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun endSession(
        @PathVariable("session") sessionId: String,
        @AuthenticationPrincipal signedInUser: SignedInUser,
        request: HttpServletRequest,
    ) = accountService.endSession(signedInUser, request.bearerKey()!!, sessionId)

    @PostMapping("/identities")
    fun addIdentity(
        @RequestBody input: AddIdentityInput,
        @AuthenticationPrincipal signedInUser: SignedInUser,
        request: HttpServletRequest,
    ): AccountResponse =
        AccountResponse(
            accountService.addIdentity(signedInUser, request.bearerKey()!!, input, request.clientAddress()),
        )

    @DeleteMapping("/identities/{identity}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeIdentity(
        @PathVariable("identity") identityId: String,
        @AuthenticationPrincipal signedInUser: SignedInUser,
    ) = accountService.removeIdentity(signedInUser, identityId)

    @PostMapping("/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteAccount(
        @RequestBody input: DeleteAccountInput,
        @AuthenticationPrincipal signedInUser: SignedInUser,
        request: HttpServletRequest,
    ) = accountService.deleteAccount(signedInUser, request.bearerKey()!!, input)
}
