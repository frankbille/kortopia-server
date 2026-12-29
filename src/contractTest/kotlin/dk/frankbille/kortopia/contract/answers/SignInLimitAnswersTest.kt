package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.kept.keptWithoutTheSeconds
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** How often somebody can try to sign in or sign up. */
class SignInLimitAnswersTest {

    private val server = TestServer(
        settings = mapOf("KORTOPIA_SIGN_UP" to "true"),
    )

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `after 10 wrong passwords the right one is refused too`() {
        server.newUser("mette")
        val login = mapOf("login" to "mette", "password" to "not the password", "device" to "Phone")
        repeat(10) {
            server.anonymous().post("/auth/sign-in", login).expect(401)
        }

        val answer = server.anonymous().post("/auth/sign-in", login + ("password" to TestServer.PASSWORD))

        keptWithoutTheSeconds(answer, window = 900).compare("people/sign-in-too-many", answer)
    }

    @Test
    fun `an address can only sign up 10 times in an hour`() {
        val signUp = mapOf("username" to "no spaces here", "password" to TestServer.PASSWORD, "device" to "Phone")
        repeat(10) {
            server.anonymous().post("/auth/sign-up", signUp).expect(400)
        }

        val answer = server.anonymous().post("/auth/sign-up", signUp)

        keptWithoutTheSeconds(answer, window = 3600).compare("people/sign-up-too-many", answer)
    }
}
