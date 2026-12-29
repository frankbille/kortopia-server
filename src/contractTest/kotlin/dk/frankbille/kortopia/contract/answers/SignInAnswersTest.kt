package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** Signing in with a password, on a server where nobody can sign up. */
class SignInAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @BeforeAll
    fun makeUsers() {
        val administrator = server.administrator()
        administrator.post(
            "/admin/users",
            mapOf("username" to "Bodil", "email" to "Bodil@example.org", "password" to TestServer.PASSWORD),
        ).expect(201)
        val disabled = administrator.post(
            "/admin/users",
            mapOf("username" to "dagny", "password" to TestServer.PASSWORD),
        ).expect(201)
        administrator.patch("/admin/users/${disabled.text("id")}", mapOf("disabled" to true)).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Accepted {

        @Test
        fun `the username gives a session`() {
            kept.compare("people/sign-in-with-username", signIn("Bodil"))
        }

        @Test
        fun `the email can be written in other letter case`() {
            kept.compare("people/sign-in-with-email", signIn("bODIL@EXAMPLE.ORG"))
        }
    }

    @Nested
    inner class Refused {

        @Test
        fun `the device must be there`() {
            val answer = server.anonymous().post(
                "/auth/sign-in",
                mapOf("login" to "Bodil", "password" to TestServer.PASSWORD),
            )

            kept.compare("people/sign-in-without-device", answer)
        }

        @Test
        fun `the device must have a name`() {
            kept.compare("people/sign-in-blank-device", signIn("Bodil", device = "  "))
        }

        @Test
        fun `the device name has at most 100 characters`() {
            kept.compare("people/sign-in-long-device", signIn("Bodil", device = "d".repeat(101)))
        }

        @Test
        fun `a field that is not in the contract is refused`() {
            val answer = server.anonymous().post(
                "/auth/sign-in",
                mapOf("login" to "Bodil", "password" to TestServer.PASSWORD, "device" to "Phone", "remember" to true),
            )

            kept.compare("people/sign-in-unknown-field", answer)
        }

        @Test
        fun `an unknown user, a wrong password and a disabled user get the same answer`() {
            val unknown = signIn("nobody")
            val wrong = signIn("Bodil", password = "not the password")
            val disabled = signIn("dagny")

            kept.compare("people/sign-in-wrong", unknown)
            assertSameAnswer(wrong, unknown)
            assertSameAnswer(disabled, unknown)
        }

        @Test
        fun `a password or a login that is too long gets the same answer too`() {
            val unknown = signIn("nobody")

            assertSameAnswer(signIn("Bodil", password = "p".repeat(201)), unknown)
            assertSameAnswer(signIn("b".repeat(255)), unknown)
        }

        @Test
        fun `nobody can sign up`() {
            val answer = server.anonymous().post(
                "/auth/sign-up",
                mapOf("username" to "frida", "password" to TestServer.PASSWORD, "device" to "Frida's phone"),
            )

            kept.compare("people/sign-up-off", answer)
        }
    }

    private fun signIn(
        login: String,
        password: String = TestServer.PASSWORD,
        device: String = "Bodil's phone",
    ): Answer =
        server.anonymous().post(
            "/auth/sign-in",
            mapOf("login" to login, "password" to password, "device" to device),
        )

    private fun assertSameAnswer(
        actual: Answer,
        expected: Answer,
    ) {
        assertThat(actual.status).isEqualTo(expected.status)
        assertThat(actual.text).isEqualTo(expected.text)
    }
}
