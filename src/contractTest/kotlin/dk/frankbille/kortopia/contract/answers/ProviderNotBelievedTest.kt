package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignature
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What comes back from the provider is checked, and nobody gets in with a token that isn't right. */
class ProviderNotBelievedTest {

    private val provider = PretendProvider()
    private val server = TestServer(settings = provider.settings())
    private val person = PretendPerson("believed", "tyra", "tyra@example.org")

    init {
        server.administrator()
            .post("/admin/users", mapOf("username" to "tyra", "email" to "tyra@example.org"))
            .expect(201)
    }

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    inner class TheIdToken {

        @AfterEach
        fun writeRightTokensAgain() {
            provider.writeIdToken = provider.signature::sign
            // It was the token, and nothing else.
            ProviderSignIn(provider, person).signIn(server.anonymous()).get("/me").expect(200)
        }

        @Test
        fun `one made for another sign-in is refused`() {
            assertIsRefused { provider.signature.sign(it + ("nonce" to "of-another-sign-in")) }
        }

        @Test
        fun `one that doesn't say which sign-in it is for is refused`() {
            assertIsRefused { provider.signature.sign(it - "nonce") }
        }

        @Test
        fun `one made for another client is refused`() {
            assertIsRefused { provider.signature.sign(it + ("aud" to "another-client")) }
        }

        @Test
        fun `one from another issuer is refused`() {
            assertIsRefused { provider.signature.sign(it + ("iss" to "https://another.example.org")) }
        }

        @Test
        fun `one that is too old is refused`() {
            val anHourAgo = System.currentTimeMillis() / 1000 - 3600

            assertIsRefused { provider.signature.sign(it + ("iat" to anHourAgo - 300) + ("exp" to anHourAgo)) }
        }

        @Test
        fun `one signed with another key is refused`() {
            assertIsRefused(ProviderSignature()::sign)
        }

        @Test
        fun `one that isn't signed is refused`() {
            assertIsRefused(provider.signature::unsigned)
        }

        @Test
        fun `one signed with the client's secret is refused`() {
            assertIsRefused { provider.signature.signWithSecret(it, PretendProvider.SECRET) }
        }

        private fun assertIsRefused(write: (Map<String, Any>) -> String) {
            provider.writeIdToken = write
            val signIn = ProviderSignIn(provider, person)
            signIn.start(server.anonymous())

            val answer = signIn.comeBack(server.anonymous()).expect(302)

            assertHasFailed(answer.header("Location"))
        }
    }

    @Nested
    inner class TheWayBack {

        @Test
        fun `an answer that says it is from another issuer is refused`() {
            val signIn = ProviderSignIn(provider, person)
            signIn.start(server.anonymous())
            val back = provider.approve(signIn.wayToProvider, person) + "&iss=https://another.example.org"

            val answer = server.anonymous().getAt(back, "Cookie" to signIn.cookie).expect(302)

            assertHasFailed(answer.header("Location"))
        }

        @Test
        fun `it is over when it took too long at the provider`() {
            val signIn = ProviderSignIn(provider, person)
            signIn.start(server.anonymous())
            assertLasts(minutes = 10)
            letItRunOut()

            val answer = signIn.comeBack(server.anonymous())

            assertThat(answer.expect(400).text("code")).isEqualTo("invalid")
        }

        @Test
        fun `the code is over when the app took too long`() {
            val signIn = ProviderSignIn(provider, person)
            val code = signIn.codeFor(server.anonymous())
            assertLasts(minutes = 2)
            letItRunOut()

            val answer = signIn.finish(server.anonymous(), code)

            assertThat(answer.expect(400).text("code")).isEqualTo("bad_code")
        }

        /** What was begun last can be used for so long. */
        private fun assertLasts(minutes: Int) {
            val until = server.database.value("SELECT MAX(expires_at) FROM oidc_attempt") as Long
            assertThat(until - System.currentTimeMillis()).isBetween((minutes - 1) * 60_000L, minutes * 60_000L)
        }

        private fun letItRunOut() {
            server.database.update("UPDATE oidc_attempt SET expires_at = ?", System.currentTimeMillis() - 1000)
        }
    }

    private fun assertHasFailed(address: String?) {
        assertThat(address).startsWith("dk.frankbille.kortopia:/signed-in?")
        assertThat(PretendProvider.query(address!!.substringAfter('?')))
            .isEqualTo(mapOf("error" to "failed", "state" to ProviderSignIn.STATE))
    }
}
