package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.kept.keptWithoutTheSeconds
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** The refusals about providers that need no provider. */
class MyIdentitiesAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `a provider the user does not have is not found`() {
        val phone = server.newUser("karla")

        val answer = phone.delete("/me/identities/00000000-0000-1000-8000-000000000001")

        kept.compare("people/identity-not-found", answer)
    }

    @Test
    fun `a code that is not from the server is refused`() {
        val phone = server.newUser("lis")

        kept.compare("people/identity-bad-code", addIdentity(phone, TestServer.PASSWORD))
    }

    @Test
    fun `the password must be right`() {
        val phone = server.newUser("maja")

        kept.compare("people/identity-wrong-password", addIdentity(phone, "not the password"))
    }

    @Test
    fun `after 10 wrong passwords the right one is refused too`() {
        val phone = server.newUser("nora")
        repeat(10) {
            addIdentity(phone, "not the password").expect(403)
        }

        val answer = addIdentity(phone, TestServer.PASSWORD)

        keptWithoutTheSeconds(answer, window = 900).compare("people/identity-too-many", answer)
    }

    private fun addIdentity(
        phone: Client,
        password: String,
    ): Answer =
        phone.post(
            "/me/identities",
            mapOf(
                "code" to "a-code-nobody-gave-out",
                "verifier" to "a-verifier-that-is-the-same-each-time-in-the-tests",
                "password" to password,
            ),
        )
}
