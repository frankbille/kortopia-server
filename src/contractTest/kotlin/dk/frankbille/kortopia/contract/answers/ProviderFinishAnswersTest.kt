package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The app swaps its code for a session, when no group decides anything. */
class ProviderFinishAnswersTest {

    private val provider = PretendProvider()
    private val server = TestServer(settings = provider.settings())
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    inner class TheUser {

        @Test
        fun `one that an administrator made with the verified email is found`() {
            makeUser("ferd")
            val person = PretendPerson("finish-1", "another-name", "ferd@example.org")

            val answer = finish(person)

            kept.compare("provider/finish-found-by-email", answer)
        }

        @Test
        fun `an email that isn't verified finds nobody`() {
            makeUser("gry")
            val person = PretendPerson("finish-2", "gry", "gry@example.org", isEmailVerified = false)

            val answer = finish(person)

            kept.compare("provider/finish-no-user", answer)
        }

        @Test
        fun `somebody unknown gets no user`() {
            val person = PretendPerson("finish-3", "ukendt", "ukendt@example.org")

            val answer = finish(person)

            kept.compare("provider/finish-no-user", answer)
        }

        @Test
        fun `with sign-up on, somebody unknown gets a new user`() {
            TestServer(settings = provider.settings() + ("KORTOPIA_SIGN_UP" to "true")).use { open ->
                val person = PretendPerson("finish-4", "nynne", "nynne@example.org")
                val signIn = ProviderSignIn(provider, person)

                val answer = signIn.finish(open.anonymous(), signIn.codeFor(open.anonymous()))

                kept.compare("provider/finish-new-user", answer)
            }
        }
    }

    @Nested
    inner class TheCode {

        private val person = PretendPerson("finish-5", "kode", "kode@example.org")

        @Test
        fun `a code that was never given is refused`() {
            val answer = ProviderSignIn(provider, person).finish(server.anonymous(), "not-a-code")

            kept.compare("provider/finish-bad-code", answer)
        }

        @Test
        fun `a code is no good with another verifier`() {
            val code = ProviderSignIn(provider, person).codeFor(server.anonymous())

            val answer = server.anonymous().post(
                "/auth/oidc/finish",
                mapOf(
                    "code" to code,
                    "verifier" to "another-verifier-that-the-app-never-made",
                    "device" to "Kode's phone",
                ),
            )

            kept.compare("provider/finish-bad-code", answer)
        }

        @Test
        fun `a code is good only once`() {
            makeUser("kode")
            val signIn = ProviderSignIn(provider, person)
            val code = signIn.codeFor(server.anonymous())
            signIn.finish(server.anonymous(), code).expect(200)

            val answer = signIn.finish(server.anonymous(), code)

            kept.compare("provider/finish-bad-code", answer)
        }
    }

    /** As an administrator does, with their email and without a password. */
    private fun makeUser(username: String) {
        server.administrator()
            .post("/admin/users", mapOf("username" to username, "email" to "$username@example.org"))
            .expect(201)
    }

    private fun finish(person: PretendPerson): Answer {
        val signIn = ProviderSignIn(provider, person)
        return signIn.finish(server.anonymous(), signIn.codeFor(server.anonymous()))
    }
}
