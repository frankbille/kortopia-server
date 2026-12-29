package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.http.HtmlForm
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.kept.callCookies
import dk.frankbille.kortopia.contract.kept.callQueryValues
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration

/** Into the backoffice with a provider, and out again. */
class BackofficeSignInAnswersTest {

    private val provider = PretendProvider()
    private val server = TestServer(settings = provider.settings() + BackofficeSignIn.settings)
    private val kept = KeptAnswers()
    private val keptPages = KeptAnswers(onEveryAnswer = KeptAnswers.ON_EVERY_PAGE)

    init {
        keptPages.call(provider.issuer, "the provider")
    }

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    inner class SigningIn {

        @Test
        fun `the sign-in page has its headers`() {
            val answer = server.anonymous().getAt("/backoffice/sign-in")

            keptPages.compareHeaders("backoffice/sign-in-page", answer)
        }

        @Test
        fun `the browser is sent to the provider with a cookie`() {
            val answer = start()

            keptPages.callQueryValues(answer.header("Location")!!, "state", "nonce", "code_challenge")
            keptPages.callCookies(answer)
            keptPages.compare("backoffice/start", answer)
        }

        @Test
        fun `an administrator comes back with the cookie of a session`() {
            val start = start()

            val answer = comeBack(start, keeper("signing-in"))

            kept.callQueryValues(answer.request, "state")
            kept.callCookies(answer)
            kept.compare("backoffice/callback", answer)
        }

        @Test
        fun `signing out takes the cookie away`() {
            val browser = BackofficeSignIn.signIn(server.anonymous(), provider, keeper("signing-out"))
            val form = HtmlForm.on(browser.getAt("/backoffice"), "/backoffice/sign-out")

            val answer = form.send(browser)

            keptPages.compare("backoffice/sign-out", answer)
            assertThat(browser.getAt("/backoffice").status).isEqualTo(303)
        }
    }

    @Nested
    inner class NotLetIn {

        @Test
        fun `somebody who said no is told so`() {
            val answer = comeBackWithError("access_denied")

            assertThat(answer.header("Location")).isEqualTo("/backoffice/sign-in?problem=cancelled")
        }

        @Test
        fun `an error from the provider is told as a failure`() {
            val answer = comeBackWithError("server_error")

            assertThat(answer.header("Location")).isEqualTo("/backoffice/sign-in?problem=failed")
        }

        @Test
        fun `somebody outside the group of administrators is told so`() {
            val person = PretendPerson("outsider", "vagn", groups = listOf("moss-friends"))

            val answer = comeBack(start(), person)

            assertThat(answer.header("Location")).isEqualTo("/backoffice/sign-in?problem=not-administrator")
        }

        @Test
        fun `a provider that says nothing about groups lets nobody in`() {
            val person = PretendPerson("without-groups", "willy", groups = null)

            val answer = comeBack(start(), person)

            assertThat(answer.header("Location")).isEqualTo("/backoffice/sign-in?problem=no-groups")
        }

        @Test
        fun `a way back that was used is told as too old`() {
            val start = start()
            val back = provider.approve(start.header("Location")!!, keeper("twice"))
            server.anonymous().getAt(back, "Cookie" to cookie(start)).expect(302)

            val answer = server.anonymous().getAt(back, "Cookie" to cookie(start))

            assertThat(answer.expect(302).header("Location")).isEqualTo("/backoffice/sign-in?problem=again")
        }
    }

    @Nested
    inner class TheSession {

        @Test
        fun `it ends 8 hours after it began`() {
            BackofficeSignIn.signIn(server.anonymous(), provider, keeper("eight-hours"))

            val lasts = server.database.value(
                "SELECT expires_at - signed_in_at FROM backoffice_session WHERE subject = ?",
                "eight-hours",
            )

            assertThat(lasts).isEqualTo(Duration.ofHours(8).toMillis())
        }

        @Test
        fun `one that has ended is sent to sign in again`() {
            val browser = BackofficeSignIn.signIn(server.anonymous(), provider, keeper("ended"))
            server.database.update(
                "UPDATE backoffice_session SET expires_at = ? WHERE subject = ?",
                System.currentTimeMillis() - 1000,
                "ended",
            )

            val answer = browser.getAt("/backoffice")

            keptPages.compare("backoffice/session-ended", answer)
        }
    }

    @Test
    fun `without a group of administrators there is no backoffice`() {
        TestServer(settings = provider.settings()).use { plain ->
            for (address in listOf("/backoffice", "/backoffice/sign-in", "/backoffice/style.css")) {
                val nobody = plain.anonymous().getAt(address)
                val signedIn = plain.administrator().getAt(address)

                assertThat(nobody.status).describedAs(address).isEqualTo(401)
                assertThat(signedIn.status).describedAs(address).isEqualTo(403)
                assertThat(nobody.text("code")).isEqualTo("not_signed_in")
                assertThat(signedIn.text("code")).isEqualTo("not_allowed")
            }
            assertThat(plain.anonymous().getAt("/backoffice/sign-in/main").status).isEqualTo(401)
        }
    }

    private fun keeper(subject: String): PretendPerson =
        PretendPerson(subject, "ida", "ida@example.org", groups = listOf("moss-keepers"))

    private fun start(): Answer =
        server.anonymous().getAt("/backoffice/sign-in/main").expect(303)

    private fun cookie(start: Answer): String =
        start.header("Set-Cookie")!!.substringBefore(';')

    private fun comeBack(
        start: Answer,
        person: PretendPerson,
    ): Answer {
        val back = provider.approve(start.header("Location")!!, person)
        return server.anonymous().getAt(back, "Cookie" to cookie(start)).expect(302)
    }

    private fun comeBackWithError(error: String): Answer {
        val start = start()
        val state = PretendProvider.query(start.header("Location")!!.substringAfter('?')).getValue("state")
        val browser: Client = server.anonymous().with("Cookie", cookie(start))
        return browser.getAt("/api/v1/auth/oidc/main/callback?error=$error&state=$state").expect(302)
    }
}
