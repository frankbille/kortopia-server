package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** A user adds a provider as a way to sign in, and takes it away again. */
class ProviderIdentityAnswersTest {

    private val provider = PretendProvider()
    private val server = TestServer(settings = provider.settings())
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    inner class Adding {

        @Test
        fun `the provider is added to the user`() {
            val user = server.newUser("nils")

            val answer = add(user, PretendPerson("identity-1", "nils", "nils@example.org"))

            kept.compare("provider/identity-added", answer)
        }

        @Test
        fun `another user's way in can't be added`() {
            val person = PretendPerson("identity-2", "olga", "olga@example.org")
            add(server.newUser("olga"), person).expect(200)

            val answer = add(server.newUser("palle"), person)

            kept.compare("provider/identity-taken", answer)
        }

        @Test
        fun `the password must be right`() {
            val user = server.newUser("runa")

            val answer = add(user, PretendPerson("identity-3", "runa"), password = "not the password of runa")

            kept.compare("provider/identity-wrong-password", answer)
        }
    }

    @Nested
    inner class Removing {

        @Test
        fun `it is taken away`() {
            val user = server.newUser("saga")
            val identity = identityOf(add(user, PretendPerson("identity-4", "saga")))

            val answer = user.delete("/me/identities/$identity")

            kept.compare("provider/identity-removed", answer)
        }

        @Test
        fun `one that isn't there isn't found`() {
            val user = server.newUser("toke")

            val answer = user.delete("/me/identities/00000000-0000-1000-8000-000000000001")

            kept.compare("provider/identity-not-found", answer)
        }

        @Test
        fun `the only way in stays`() {
            server.administrator()
                .post("/admin/users", mapOf("username" to "ulla", "email" to "ulla@example.org"))
                .expect(201)
            val signIn = ProviderSignIn(provider, PretendPerson("identity-5", "ulla", "ulla@example.org"))
            val user = signIn.signIn(server.anonymous())

            val answer = user.delete("/me/identities/${identityOf(user.get("/me"))}")

            kept.call(identityOf(user.get("/me")), "the identity")
            kept.compare("provider/identity-last-way-in", answer)
        }
    }

    private fun add(
        user: Client,
        person: PretendPerson,
        password: String = TestServer.PASSWORD,
    ): Answer {
        val code = ProviderSignIn(provider, person).codeFor(server.anonymous())
        return user.post(
            "/me/identities",
            mapOf("code" to code, "verifier" to ProviderSignIn.VERIFIER, "password" to password),
        )
    }

    private fun identityOf(me: Answer): String =
        me.expect(200).json.get("identities").single().get("id").asString()
}
