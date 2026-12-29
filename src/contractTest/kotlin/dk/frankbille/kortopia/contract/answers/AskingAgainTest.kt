package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.provider.Friends
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderFailure
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * What the provider's answers mean for the sessions of somebody, when it is asked again whether they may go on. Only a
 * clear no ends anything: nobody is signed out because the provider has trouble.
 */
class AskingAgainTest {

    private val provider = PretendProvider(givesRefreshTokens = true)
    private val server = TestServer(
        settings = provider.settings() + ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends"),
    )
    private val friends = Friends(server, provider)

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    inner class AGoodAnswer {

        @Test
        fun `the 30 days begin again`() {
            val phone = friends.signIn(friends.friend("astrid"))
            friends.makeAnswerOld(phone, Duration.ofDays(29))

            friends.askAndWaitForNewToken(phone)

            assertIsNow(friends.saved(phone, "confirmed_at"))
        }

        @Test
        fun `the next time is an hour later`() {
            val phone = friends.signIn(friends.friend("birk"))

            friends.askAndWaitForNewToken(phone)

            assertIsInAnHour(friends.saved(phone, "ask_at"))
        }
    }

    @Nested
    inner class Trouble {

        @Test
        fun `somebody stays signed in while the provider has trouble, and it is asked again in an hour`() {
            val away = friends.friend("dagny")
            val forgotten = friends.friend("ebbe")
            provider.failAbout(away, ProviderFailure(503, "temporarily_unavailable"))
            // The server isn't known there any more. That is for whoever runs it, and not about the person.
            provider.failAbout(forgotten, ProviderFailure(401, "invalid_client"))
            val phones = listOf(away, forgotten).associateWith(friends::signIn)
            val tokens = phones.mapValues { friends.saved(it.value, "refresh_token") }

            phones.values.forEach(friends::askAgainWith)

            for ((person, phone) in phones) {
                // It tries for a while before it gives up.
                server.waitUntil("it is put off for an hour", within = Duration.ofMinutes(1)) {
                    phone.get("/me").expect(200)
                    friends.saved(phone, "ask_at") as Long > inAnHour() - A_WHILE
                }
                assertThat(provider.failedAbout).contains(person.subject)
                assertThat(friends.saved(phone, "refresh_token")).isEqualTo(tokens[person])
                phone.get("/me").expect(200)
            }
            assertThat(provider.badRefreshTokens).isEmpty()
        }

        @Test
        fun `an answer without groups is neither a yes nor a no`() {
            val person = friends.friend("frode")
            val phone = friends.signIn(person)
            friends.makeAnswerOld(phone, Duration.ofDays(5))
            val before = friends.saved(phone, "confirmed_at")
            provider.change(person.copy(groups = null))

            // The new token is saved all the same, as the one before is used up.
            friends.askAndWaitForNewToken(phone)
            friends.askAndWaitForNewToken(phone)

            assertThat(friends.saved(phone, "confirmed_at")).isEqualTo(before)
            assertThat(provider.badRefreshTokens).isEmpty()
        }
    }

    @Nested
    inner class ANo {

        @Test
        fun `somebody taken out of the group is signed out everywhere at once`() {
            val person = friends.friend("gerda")
            val phone = friends.signIn(person)
            val tablet = friends.signIn(person)

            provider.change(person.copy(groups = emptyList()))
            friends.askAgainWith(phone)

            waitUntilSignedOut(phone)
            tablet.get("/me").expect(401)
        }

        @Test
        fun `when a token is over, the other devices are asked about too`() {
            val person = friends.friend("hakon")
            val phone = friends.signIn(person)
            val tablet = friends.signIn(person)

            provider.remove(person)
            friends.askAgainWith(phone)

            waitUntilSignedOut(phone)
            waitUntilSignedOut(tablet)
        }

        @Test
        fun `a session from a password ends too`() {
            val person = friends.friend("inger")
            val phone = server.newUser("inger")
            val tablet = server.anonymous().signIn("inger", TestServer.PASSWORD, "Inger's tablet")
            friends.add(phone, person).expect(200)
            tablet.get("/me").expect(200)

            provider.change(person.copy(groups = emptyList()))
            friends.askAgainWith(phone)

            waitUntilSignedOut(phone)
            tablet.get("/me").expect(401)
        }
    }

    @Nested
    inner class SessionsFromAPassword {

        @Test
        fun `they go by the person's last sign-in at the provider`() {
            val phone = server.newUser("jens")
            val tablet = server.anonymous().signIn("jens", TestServer.PASSWORD, "Jens's tablet")
            friends.add(phone, friends.friend("jens")).expect(200)

            friends.makeAnswerOld(tablet, Duration.ofDays(29))
            tablet.get("/me").expect(200)
            friends.makeAnswerOld(tablet, Duration.ofDays(31))

            tablet.get("/me").expect(401)
            // This one has a token of its own, so it stands by itself.
            phone.get("/me").expect(200)
        }
    }

    /** They are the way in when the provider is away. */
    @Nested
    inner class AdministratorsWithAPassword {

        @Test
        fun `no group decides about them`() {
            val person = friends.friend("karla")
            val phone = server.newUser("karla", administrator = true)
            friends.add(phone, person).expect(200)

            friends.makeAnswerOld(phone, Duration.ofDays(31))
            assertGoesOn(phone)

            provider.change(person.copy(groups = emptyList()))
            friends.askAgainWith(phone)
            server.waitUntil("the provider has said no") {
                phone.get("/me").expect(200)
                friends.saved(phone, "refresh_token") == null
            }
            assertGoesOn(phone)
        }

        private fun assertGoesOn(phone: Client) {
            phone.get("/me").expect(200)
            server.anonymous().signIn("karla", TestServer.PASSWORD, "Karla's tablet").get("/me").expect(200)
        }
    }

    private fun waitUntilSignedOut(phone: Client) {
        server.waitUntil("the session has ended") { phone.get("/me").status == 401 }
    }

    private fun assertIsNow(time: Any?) {
        assertThat(time as Long).isCloseTo(System.currentTimeMillis(), within(A_WHILE))
    }

    private fun assertIsInAnHour(time: Any?) {
        assertThat(time as Long).isCloseTo(inAnHour(), within(A_WHILE))
    }

    private fun inAnHour(): Long =
        System.currentTimeMillis() + Duration.ofHours(1).toMillis()

    private companion object {

        val A_WHILE = Duration.ofMinutes(3).toMillis()
    }
}
