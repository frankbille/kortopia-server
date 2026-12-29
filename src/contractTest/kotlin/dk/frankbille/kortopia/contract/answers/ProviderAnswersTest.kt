package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.kept.Checksum
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.kept.callCookies
import dk.frankbille.kortopia.contract.kept.callQueryValues
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The browser's way to a provider and back, when no group decides anything. */
class ProviderAnswersTest {

    private val provider = PretendProvider()
    private val server = TestServer(settings = provider.settings())
    private val kept = KeptAnswers()
    private val person = PretendPerson("traveller", "ferd", "ferd@example.org")

    init {
        kept.call(provider.issuer, "the provider")
    }

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    inner class Starting {

        @Test
        fun `the browser is sent to the provider with a cookie`() {
            val answer = ProviderSignIn(provider, person).start(server.anonymous())

            kept.callQueryValues(answer.header("Location")!!, "state", "nonce", "code_challenge")
            kept.callCookies(answer)
            kept.compare("provider/start", answer)
        }

        @Test
        fun `the challenge must be a checksum`() {
            val answer = server.anonymous().get("/auth/oidc/main/start?challenge=short&state=${ProviderSignIn.STATE}")

            kept.compare("provider/start-bad-challenge", answer)
        }

        @Test
        fun `the state must be long enough`() {
            val challenge = Checksum.of(ProviderSignIn.VERIFIER)

            val answer = server.anonymous().get("/auth/oidc/main/start?challenge=$challenge&state=short")

            kept.compare("provider/start-bad-state", answer)
        }

        @Test
        fun `a provider that isn't set up isn't found`() {
            val path = ProviderSignIn(provider, person).startPath.replace("/main/", "/nobody/")

            val answer = server.anonymous().get(path)

            kept.compare("provider/start-unknown-provider", answer)
        }

        @Test
        fun `an address can't begin more than 60 times in a while`() {
            TestServer(settings = provider.settings()).use { busy ->
                val signIn = ProviderSignIn(provider, person)
                repeat(60) { signIn.start(busy.anonymous()) }

                val start = busy.anonymous().get(signIn.startPath)
                val finish = signIn.finish(busy.anonymous(), "a code")

                for (answer in listOf(start, finish)) {
                    val seconds = answer.header("Retry-After")!!
                    assertThat(seconds.toLong()).isBetween(800, 900)
                    kept.call(seconds, "about 900 seconds")
                }
                kept.compare("provider/start-too-many", start)
                kept.compare("provider/finish-too-many", finish)
            }
        }

        @Test
        fun `a provider that can't be reached is said to be away`() {
            val closed = PretendProvider()
            closed.close()

            TestServer(settings = closed.settings()).use { alone ->
                val answer = alone.anonymous().get(ProviderSignIn(closed, person).startPath)

                kept.compare("provider/start-provider-unavailable", answer)
            }
        }
    }

    @Nested
    inner class ComingBack {

        @Test
        fun `the app gets a code and its own state`() {
            val signIn = begun()

            val answer = signIn.comeBack(server.anonymous())

            hideWhatWasSent(answer)
            kept.callQueryValues(answer.header("Location")!!, "code")
            kept.callCookies(answer)
            kept.compare("provider/callback", answer)
        }

        @Test
        fun `the app is told that the person said no`() {
            val answer = comeBackWith("access_denied")

            kept.compare("provider/callback-cancelled", answer)
        }

        @Test
        fun `the app is told that it didn't work`() {
            val answer = comeBackWith("server_error")

            kept.compare("provider/callback-failed", answer)
        }

        @Test
        fun `a browser without the cookie is refused`() {
            val back = provider.approve(wayToProvider(start()), person)

            val answer = server.anonymous().getAt(back)

            hideWhatWasSent(answer)
            kept.compare("provider/callback-without-cookie", answer)
        }

        @Test
        fun `a browser with another cookie is refused`() {
            val back = provider.approve(wayToProvider(start()), person)
            val another = start()

            val answer = server.anonymous().getAt(back, "Cookie" to cookie(another))

            hideWhatWasSent(answer)
            kept.compare("provider/callback-other-browser", answer)
        }

        @Test
        fun `a state that was never made is refused`() {
            val answer = server.anonymous().getAt(
                "/api/v1/auth/oidc/main/callback?code=a-code&state=a-state-that-nobody-made",
                "Cookie" to cookie(start()),
            )

            kept.compare("provider/callback-unknown-state", answer)
        }

        @Test
        fun `the same way back can't be used twice`() {
            val signIn = begun()
            signIn.comeBack(server.anonymous()).expect(302)

            val answer = signIn.comeBack(server.anonymous())

            hideWhatWasSent(answer)
            kept.compare("provider/callback-used", answer)
        }
    }

    private fun begun(): ProviderSignIn =
        ProviderSignIn(provider, person).also { it.start(server.anonymous()) }

    private fun start(): Answer =
        ProviderSignIn(provider, person).start(server.anonymous())

    private fun wayToProvider(start: Answer): String =
        start.header("Location")!!

    private fun cookie(start: Answer): String =
        start.header("Set-Cookie")!!.substringBefore(';')

    /** The provider sends the browser back with an error instead of a code. */
    private fun comeBackWith(error: String): Answer {
        val start = start()
        val state = PretendProvider.query(wayToProvider(start).substringAfter('?')).getValue("state")
        val answer = server.anonymous().getAt(
            "/api/v1/auth/oidc/main/callback?error=$error&state=$state",
            "Cookie" to cookie(start),
        )
        hideWhatWasSent(answer)
        kept.callCookies(answer)
        return answer
    }

    private fun hideWhatWasSent(answer: Answer) {
        kept.callQueryValues(answer.request, "state")
    }
}
