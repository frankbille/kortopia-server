package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.provider.Friends
import dk.frankbille.kortopia.contract.provider.PretendProvider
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
    private val friends = Friends(server, provider)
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
            val answer = friends.trySigningIn(friends.friend("mira"))

            kept.compare("provider/finish-in-group", answer)
        }

        @Test
        fun `somebody with a picture is told where it is`() {
            val answer = friends.trySigningIn(friends.friend("ida").copy(picture = "https://id.example.org/ida.png"))

            kept.compare("provider/finish-with-picture", answer)
        }

        @Test
        fun `somebody outside the group is refused`() {
            val answer = friends.trySigningIn(friends.stranger("vagn"))

            kept.compare("provider/finish-not-in-group", answer)
        }

        @Test
        fun `somebody outside the group can't be added to a user`() {
            val user = server.newUser("willy")

            val answer = friends.add(user, friends.stranger("yrsa"))

            kept.compare("provider/identity-not-in-group", answer)
        }

        @Test
        fun `a password doesn't go round the provider`() {
            friends.add(server.newUser("aksel"), friends.friend("aksel")).expect(200)

            val answer = server.anonymous().post(
                "/auth/sign-in",
                mapOf("login" to "aksel", "password" to TestServer.PASSWORD, "device" to "Aksel's tablet"),
            )

            kept.compare("provider/sign-in-use-provider", answer)
        }

        @Test
        fun `the user can't take the deciding provider away`() {
            val user = server.newUser("bodil")
            val added = friends.add(user, friends.friend("bodil")).expect(200)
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
            val person = friends.friend("carl")
            var phone = friends.signIn(person)

            friends.askAndWaitForNewToken(phone)
            phone = renew(phone)
            friends.askAndWaitForNewToken(phone)
            val newer = renew(phone)
            // The newest key isn't used yet, so the one before still works, also for the token.
            friends.askAndWaitForNewToken(phone)
            friends.askAndWaitForNewToken(newer)

            newer.get("/me").expect(200)
            assertThat(provider.askedAgain.count { it == person.subject }).isEqualTo(4)
            assertThat(provider.badRefreshTokens).isEmpty()
        }

        @Test
        fun `a picture comes, and goes away again, for somebody who stays signed in`() {
            val person = friends.friend("jorun")
            val phone = friends.signIn(person)

            provider.change(person.copy(picture = "https://id.example.org/jorun.png"))
            friends.askAndWaitForNewToken(phone)
            server.waitUntil("the picture has come") { phone.get("/me").json.has("picture") }
            kept.compare("provider/me-with-picture", phone.get("/me"))

            provider.change(person)
            friends.askAndWaitForNewToken(phone)
            server.waitUntil("the picture is gone") { !phone.get("/me").json.has("picture") }
        }

        @Test
        fun `somebody taken out of the group is signed out`() {
            val person = friends.friend("dora")
            val phone = friends.signIn(person)

            provider.change(person.copy(groups = emptyList()))
            friends.askAgainWith(phone)

            server.waitUntil("the session has ended") { phone.get("/me").status == 401 }
            kept.compare("provider/session-ended", phone.get("/me"))
        }

        @Test
        fun `somebody whose account is gone is signed out`() {
            val person = friends.friend("egon")
            val phone = friends.signIn(person)

            provider.remove(person)
            friends.askAgainWith(phone)

            server.waitUntil("the session has ended") { phone.get("/me").status == 401 }
        }

        @Test
        fun `signing out takes the token back at the provider`() {
            val person = friends.friend("frida")
            val phone = friends.signIn(person)

            phone.post("/auth/sign-out").expect(204)

            server.waitUntil("the token is taken back") { person.subject in provider.revokedFor }
        }
    }

    @Nested
    inner class DaysWithoutAnAnswer {

        @Test
        fun `a session goes on for 30 days`() {
            val person = friends.friend("gorm")
            val phone = friends.signIn(person)

            friends.makeAnswerOld(phone, Duration.ofDays(29))

            phone.get("/me").expect(200)
        }

        @Test
        fun `a session is over after 30 days`() {
            val person = friends.friend("hedda")
            val phone = friends.signIn(person)

            friends.makeAnswerOld(phone, Duration.ofDays(31))

            kept.compare("provider/session-ended", phone.get("/me"))
        }
    }

    private fun renew(phone: Client): Client =
        phone.withKey(phone.post("/auth/renew").expect(200).text("key"))
}
