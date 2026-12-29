package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** Signing in with a provider whose groups decide who may use the app and the backoffice. */
class ProviderAnswersTest {

    private val provider = PretendProvider(givesRefreshTokens = true)
    private val server = TestServer(
        settings = provider.settings() + BackofficeSignIn.settings + ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends"),
    )
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    inner class SigningIn {

        @Test
        fun `somebody in the group gets a user and a session`() {
            val mira = PretendPerson("person-1", "mira", "mira@example.org", groups = listOf("moss-friends"))
            val signIn = ProviderSignIn(provider, mira)

            val code = signIn.codeFor(server.anonymous())
            val session = signIn.finish(server.anonymous(), code)

            kept.compare("provider/finish", session)
        }

        @Test
        fun `an administrator gets into the backoffice`() {
            val ida = PretendPerson("person-2", "ida", "ida@example.org", groups = listOf("moss-keepers"))

            val browser = BackofficeSignIn.signIn(server.anonymous(), provider, ida)

            assertThat(browser.getAt("/backoffice").status).isEqualTo(200)
        }
    }
}
