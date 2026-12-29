package dk.frankbille.kortopia.server.signin

import dk.frankbille.kortopia.server.session.SignedInUser
import dk.frankbille.kortopia.server.web.bearerKey
import dk.frankbille.kortopia.server.web.clientAddress
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/auth")
class SignInController(
    private val signInService: SignInService,
) {

    @PostMapping("/sign-in")
    fun signIn(
        @RequestBody input: SignInInput,
        request: HttpServletRequest,
    ): BegunSessionResponse = BegunSessionResponse(signInService.signIn(input, request.clientAddress()))

    @PostMapping("/sign-up")
    fun signUp(
        @RequestBody input: SignUpInput,
        request: HttpServletRequest,
    ): BegunSessionResponse = BegunSessionResponse(signInService.signUp(input, request.clientAddress()))

    @PostMapping("/oidc/finish")
    fun finishProviderSignIn(
        @RequestBody input: FinishProviderSignInInput,
        request: HttpServletRequest,
    ): BegunSessionResponse = BegunSessionResponse(signInService.finishProviderSignIn(input, request.clientAddress()))

    @PostMapping("/renew")
    fun renewKey(
        @AuthenticationPrincipal signedInUser: SignedInUser,
        request: HttpServletRequest,
    ): BegunSessionResponse = BegunSessionResponse(signInService.renewKey(signedInUser, request.bearerKey()!!))

    @PostMapping("/sign-out")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun signOut(
        @AuthenticationPrincipal signedInUser: SignedInUser,
        request: HttpServletRequest,
    ) = signInService.signOut(signedInUser, request.bearerKey()!!)
}
