package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration

/** A provider whose group decides who may use the app, and that can be asked again later. */
class GroupAnswersTest {

    private val provider = PretendProvider(givesRefreshTokens = true)
    private val server = TestServer(
        settings = provider.settings() + ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends"),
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
            val signIn = ProviderSignIn(provider, friend("mira"))

            val answer = signIn.finish(server.anonymous(), signIn.codeFor(server.anonymous()))

            kept.compare("provider/finish-in-group", answer)
        }

        @Test
        fun `somebody outside the group is refused`() {
            val signIn = ProviderSignIn(provider, stranger("vagn"))

            val answer = signIn.finish(server.anonymous(), signIn.codeFor(server.anonymous()))

            kept.compare("provider/finish-not-in-group", answer)
        }

        @Test
        fun `somebody outside the group can't be added to a user`() {
            val user = server.newUser("willy")

            val answer = add(user, stranger("yrsa"))

            kept.compare("provider/identity-not-in-group", answer)
        }

        @Test
        fun `a password doesn't go round the provider`() {
            add(server.newUser("aksel"), friend("aksel")).expect(200)

            val answer = server.anonymous().post(
                "/auth/sign-in",
                mapOf("login" to "aksel", "password" to TestServer.PASSWORD, "device" to "Aksel's tablet"),
            )

            kept.compare("provider/sign-in-use-provider", answer)
        }

        @Test
        fun `the user can't take the deciding provider away`() {
            val user = server.newUser("bodil")
            val added = add(user, friend("bodil")).expect(200)
            val identity = added.json.get("identities").single().get("id").asString()
            kept.call(identity, "the identity")

            val answer = user.delete("/me/identities/$identity")

            kept.compare("provider/identity-provider-decides", answer)
        }
    }

    @Nested
    inner class AskingAgain {

        @Test
        fun `the new token is saved and the session goes on`() {
            val person = friend("carl")
            var phone = signIn(person)

            askAndWaitForNewToken(phone, person)
            phone = renew(phone)
            askAndWaitForNewToken(phone, person)
            val newer = renew(phone)
            // The newest key isn't used yet, so the one before still works, also for the token.
            askAndWaitForNewToken(phone, person)
            askAndWaitForNewToken(newer, person)

            newer.get("/me").expect(200)
            assertThat(provider.askedAgain.count { it == person.subject }).isEqualTo(4)
            assertThat(provider.badRefreshTokens).isEmpty()
        }

        @Test
        fun `somebody taken out of the group is signed out`() {
            val person = friend("dora")
            val phone = signIn(person)

            provider.change(person.copy(groups = emptyList()))
            askAgainAbout(person)

            server.waitUntil("the session has ended") { phone.get("/me").status == 401 }
            kept.compare("provider/session-ended", phone.get("/me"))
        }

        @Test
        fun `somebody whose account is gone is signed out`() {
            val person = friend("egon")
            val phone = signIn(person)

            provider.remove(person)
            askAgainAbout(person)

            server.waitUntil("the session has ended") { phone.get("/me").status == 401 }
        }

        @Test
        fun `signing out takes the token back at the provider`() {
            val person = friend("frida")
            val phone = signIn(person)

            phone.post("/auth/sign-out").expect(204)

            server.waitUntil("the token is taken back") { person.subject in provider.revokedFor }
        }
    }

    @Nested
    inner class DaysWithoutAnAnswer {

        @Test
        fun `a session goes on for 30 days`() {
            val person = friend("gorm")
            val phone = signIn(person)

            makeAnswerOld(person, Duration.ofDays(29))

            phone.get("/me").expect(200)
        }

        @Test
        fun `a session is over after 30 days`() {
            val person = friend("hedda")
            val phone = signIn(person)

            makeAnswerOld(person, Duration.ofDays(31))

            kept.compare("provider/session-ended", phone.get("/me"))
        }
    }

    private fun friend(name: String): PretendPerson =
        PretendPerson("group-$name", name, "$name@example.org", groups = listOf("moss-friends"))

    private fun stranger(name: String): PretendPerson =
        PretendPerson("group-$name", name, "$name@example.org", groups = listOf("moss-others"))

    private fun signIn(person: PretendPerson): Client =
        ProviderSignIn(provider, person).signIn(server.anonymous())

    private fun add(
        user: Client,
        person: PretendPerson,
    ): Answer {
        val code = ProviderSignIn(provider, person).codeFor(server.anonymous())
        return user.post(
            "/me/identities",
            mapOf("code" to code, "verifier" to ProviderSignIn.VERIFIER, "password" to TestServer.PASSWORD),
        )
    }

    private fun renew(phone: Client): Client =
        phone.withKey(phone.post("/auth/renew").expect(200).text("key"))

    /** The provider is asked the next time the session is used. */
    private fun askAgainAbout(person: PretendPerson) {
        server.database.update(
            "UPDATE session SET ask_at = 0 WHERE identity_id = (SELECT id FROM identity WHERE subject = ?)",
            person.subject,
        )
    }

    private fun askAndWaitForNewToken(
        phone: Client,
        person: PretendPerson,
    ) {
        val before = tokenOf(person)
        askAgainAbout(person)
        server.waitUntil("a new token is saved") {
            phone.get("/me").expect(200)
            tokenOf(person) != before
        }
    }

    private fun tokenOf(person: PretendPerson): Any? =
        server.database.value(
            "SELECT refresh_token FROM session WHERE identity_id = (SELECT id FROM identity WHERE subject = ?)",
            person.subject,
        )

    private fun makeAnswerOld(
        person: PretendPerson,
        age: Duration,
    ) {
        server.database.update(
            """
            UPDATE session SET confirmed_at = confirmed_at - ?, ask_at = ?
            WHERE identity_id = (SELECT id FROM identity WHERE subject = ?)
            """.trimIndent(),
            age.toMillis(),
            System.currentTimeMillis() + Duration.ofDays(1).toMillis(),
            person.subject,
        )
    }
}
