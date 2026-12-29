package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** Making a user for yourself. Each request comes from an address of its own, as there is a limit for each address. */
class SignUpAnswersTest {

    private val server = TestServer(
        settings = mapOf("KORTOPIA_SIGN_UP" to "true", "KORTOPIA_TRUST_PROXY" to "true"),
    )
    private val kept = KeptAnswers()
    private var addresses = 0

    @BeforeAll
    fun makeTheUserThatIsThere() {
        signUp("Gerda", email = "gerda@example.org").expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Accepted {

        @Test
        fun `a new user gets a session`() {
            kept.compare("people/sign-up", signUp("hedda", email = "Hedda@example.org"))
        }

        @Test
        fun `the email can be left out`() {
            kept.compare("people/sign-up-without-email", signUp("inge"))
        }
    }

    @Nested
    inner class Invalid {

        @Test
        fun `the username can not have a space`() {
            kept.compare("people/sign-up-bad-username", signUp("moss keeper"))
        }

        @Test
        fun `the email must be an address`() {
            kept.compare("people/sign-up-bad-email", signUp("jytte", email = "jytte at example.org"))
        }

        @Test
        fun `a field that is not in the contract is refused`() {
            val body = mapOf(
                "username" to "jytte",
                "password" to TestServer.PASSWORD,
                "device" to "Phone",
                "administrator" to true,
            )

            val answer = nextAddress().post("/auth/sign-up", body)

            kept.compare("people/sign-up-unknown-field", answer)
        }
    }

    @Nested
    inner class BadPassword {

        @Test
        fun `it can not be short`() {
            kept.compare("people/sign-up-password-short", signUp("karen", password = "Qx7!kvbn2"))
        }

        @Test
        fun `it can not be endless`() {
            kept.compare("people/sign-up-password-long", signUp("karen", password = "Qx7!kvbn2z".repeat(20) + "!"))
        }

        @Test
        fun `it needs different characters`() {
            kept.compare("people/sign-up-password-same-characters", signUp("karen", password = "abababababab"))
        }

        @Test
        fun `it can not contain the username`() {
            val answer = signUp("karen", password = "mossy KAREN of the hollow")

            kept.compare("people/sign-up-password-has-username", answer)
        }

        @Test
        fun `it can not be a common one`() {
            kept.compare("people/sign-up-password-common", signUp("karen", password = "password1234"))
        }
    }

    @Nested
    inner class Taken {

        @Test
        fun `a username can not be used again`() {
            kept.compare("people/sign-up-username-taken", signUp("Gerda"))
        }

        @Test
        fun `not in other letter case either`() {
            kept.compare("people/sign-up-username-taken-other-case", signUp("gERDA"))
        }

        @Test
        fun `an email can not be used again`() {
            kept.compare("people/sign-up-email-taken", signUp("lone", email = "GERDA@example.org"))
        }
    }

    private fun nextAddress() =
        server.anonymous().with("X-Forwarded-For", "192.0.2.${++addresses}")

    private fun signUp(
        username: String,
        email: String? = null,
        password: String = TestServer.PASSWORD,
    ): Answer {
        val body = mapOf("username" to username, "password" to password, "device" to "New phone")
        return nextAddress().post(
            "/auth/sign-up",
            if (email == null) body else body + ("email" to email),
        )
    }
}
