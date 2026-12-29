package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.provider.Friends
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** Which user somebody gets who comes from a provider for the first time. Never one that may be another person's. */
class ProviderFindsUserTest {

    /** Users are made by an administrator, and found by the email that was written on them. */
    @Nested
    inner class ByEmail {

        private val provider = PretendProvider()
        private val server = TestServer(settings = provider.settings())
        private val friends = Friends(server, provider)

        @AfterAll
        fun stop() {
            server.close()
            provider.close()
        }

        @Test
        fun `an administrator is never found`() {
            makeUser("asta", administrator = true)

            assertHasNoUser(friends.trySigningIn(friends.friend("asta")))
        }

        @Test
        fun `a user who is turned off isn't found`() {
            val id = makeUser("bo")
            server.administrator().patch("/admin/users/$id", mapOf("disabled" to true)).expect(200)

            assertHasNoUser(friends.trySigningIn(friends.friend("bo")))
        }

        @Test
        fun `a user who is somebody at the provider already isn't found by another one`() {
            makeUser("cilla")
            friends.trySigningIn(friends.friend("cilla")).expect(200)

            val another = friends.friend("cilla").copy(subject = "group-another-cilla")

            assertHasNoUser(friends.trySigningIn(another))
        }

        @Test
        fun `the email is the same in capitals`() {
            makeUser("ditte")

            val answer = friends.trySigningIn(friends.friend("ditte").copy(email = "Ditte@Example.org"))

            assertThat(answer.expect(200).json.at("/user/username").asString()).isEqualTo("ditte")
        }

        /** Gives the id. They have no password. */
        private fun makeUser(
            username: String,
            administrator: Boolean = false,
        ): String {
            val about = mapOf(
                "username" to username,
                "email" to "$username@example.org",
                "administrator" to administrator,
            )
            return server.administrator().post("/admin/users", about).expect(201).text("id")
        }
    }

    /** Everybody can make a user, and write any email on it. */
    @Nested
    inner class WithSignUp {

        private val provider = PretendProvider()
        private val server = TestServer(settings = provider.settings() + ("KORTOPIA_SIGN_UP" to "true"))
        private val friends = Friends(server, provider)

        @AfterAll
        fun stop() {
            server.close()
            provider.close()
        }

        @Test
        fun `an email that somebody wrote themselves finds nobody`() {
            val mallory = signUp("mallory", "mira@example.org")

            val mira = friends.signIn(friends.friend("mira"))

            assertThat(mira.get("/me").expect(200).text("username")).isEqualTo("mira")
            assertThat(mira.get("/me").text("id")).isNotEqualTo(mallory.get("/me").text("id"))
            assertThat(mallory.get("/me").json.get("identities")).isEmpty()
        }

        @Test
        fun `a name that is taken gets a number`() {
            signUp("nora", null)

            val nora = friends.signIn(friends.friend("nora"))

            assertThat(nora.get("/me").expect(200).text("username")).isEqualTo("nora2")
        }

        private fun signUp(
            username: String,
            email: String?,
        ): Client {
            val about = mapOf("username" to username, "password" to TestServer.PASSWORD, "device" to "Phone")
            val body = if (email == null) about else about + ("email" to email)
            return server.anonymous().withKey(server.anonymous().post("/auth/sign-up", body).expect(200).text("key"))
        }
    }

    /** Those in the group get a user the first time. */
    @Nested
    inner class WithAGroup {

        private val provider = PretendProvider()
        private val server = TestServer(
            settings = provider.settings() + ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends"),
        )
        private val friends = Friends(server, provider)

        @AfterAll
        fun stop() {
            server.close()
            provider.close()
        }

        @Test
        fun `somebody who may have a user already is told to add the provider to it`() {
            server.newUser("olga")

            val answer = friends.trySigningIn(friends.friend("olga"))

            KeptAnswers().compare("provider/finish-user-may-be-yours", answer)
            assertThat(count("app_user WHERE username LIKE 'olga%'")).isEqualTo(1)
            assertThat(count("identity WHERE subject = 'group-olga'")).isEqualTo(0)
        }

        @Test
        fun `a user who is turned off isn't let in, and doesn't get a new one`() {
            val person = friends.friend("per")
            val id = friends.signIn(person).get("/me").text("id")
            server.administrator().patch("/admin/users/$id", mapOf("disabled" to true)).expect(200)

            assertHasNoUser(friends.trySigningIn(person))
            assertThat(count("app_user WHERE username LIKE 'per%'")).isEqualTo(1)
        }

        @Test
        fun `two with the same name at the provider are two users`() {
            val first = PretendPerson("group-first-rosa", "rosa", groups = listOf("moss-friends"))

            friends.signIn(first)
            val second = friends.signIn(first.copy(subject = "group-second-rosa"))

            assertThat(second.get("/me").expect(200).text("username")).isEqualTo("rosa2")
        }

        private fun count(rows: String): Long =
            server.database.value("SELECT COUNT(*) FROM $rows") as Long
    }

    private fun assertHasNoUser(answer: Answer) {
        KeptAnswers().compare("provider/finish-no-user", answer)
    }
}
