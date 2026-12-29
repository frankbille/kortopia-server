package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.kept.keptWithoutTheSeconds
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The user themselves and their password. */
class MeAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class WhoIAm {

        @Test
        fun `a user with everything`() {
            server.administrator().post(
                "/admin/users",
                mapOf(
                    "username" to "Tove",
                    "email" to "Tove@example.org",
                    "password" to TestServer.PASSWORD,
                    "administrator" to true,
                ),
            ).expect(201)
            val phone = server.anonymous().signIn("Tove", TestServer.PASSWORD, "Tove's phone")

            kept.compare("people/me", phone.get("/me"))
        }

        @Test
        fun `a user with little`() {
            val phone = server.newUser("ulla")

            kept.compare("people/me-with-little", phone.get("/me"))
        }
    }

    @Nested
    inner class ChangingThePassword {

        @Test
        fun `the other sessions end and the old password stops working`() {
            val phone = server.newUser("vibe")
            val tablet = server.anonymous().signIn("vibe", TestServer.PASSWORD, "Tablet")

            val answer = changePassword(phone, TestServer.PASSWORD, NEW_PASSWORD)

            kept.compare("people/password-changed", answer)
            phone.get("/me").expect(200)
            tablet.get("/me").expect(401)
            server.anonymous().post(
                "/auth/sign-in",
                mapOf("login" to "vibe", "password" to TestServer.PASSWORD, "device" to "Phone"),
            ).expect(401)
            server.anonymous().signIn("vibe", NEW_PASSWORD, "Phone")
        }

        @Test
        fun `a bad new password is refused`() {
            val phone = server.newUser("winnie")

            kept.compare("people/password-bad", changePassword(phone, TestServer.PASSWORD, "short"))
        }

        @Test
        fun `the current password must be right`() {
            val phone = server.newUser("yrsa")

            kept.compare("people/password-wrong", changePassword(phone, "not the password", NEW_PASSWORD))
        }

        @Test
        fun `after 10 wrong ones the right one is refused too`() {
            val phone = server.newUser("asta")
            repeat(10) {
                changePassword(phone, "not the password", NEW_PASSWORD).expect(403)
            }

            val answer = changePassword(phone, TestServer.PASSWORD, NEW_PASSWORD)

            keptWithoutTheSeconds(answer, window = 900).compare("people/password-too-many", answer)
        }
    }

    @Nested
    inner class SettingTheFirstPassword {

        @Test
        fun `a user who just signed in can set one`() {
            val phone = userWithoutPassword("benta", signedInSecondsAgo = 540)

            val answer = phone.put("/me/password", mapOf("new" to NEW_PASSWORD))

            answer.expect(204)
            server.anonymous().signIn("benta", NEW_PASSWORD, "Phone")
        }

        @Test
        fun `after 10 minutes they must sign in again`() {
            val phone = userWithoutPassword("dorte", signedInSecondsAgo = 660)

            val answer = phone.put("/me/password", mapOf("new" to NEW_PASSWORD))

            kept.compare("people/sign-in-again", answer)
        }
    }

    private fun changePassword(
        phone: Client,
        current: String,
        new: String,
    ): Answer =
        phone.put("/me/password", mapOf("current" to current, "new" to new))

    private fun userWithoutPassword(
        username: String,
        signedInSecondsAgo: Int,
    ): Client {
        val phone = server.newUser(username)
        val id = phone.get("/me").text("id")
        server.database.update("UPDATE app_user SET password_hash = NULL WHERE id = ?", id)
        server.database.update(
            "UPDATE session SET signed_in_at = ? WHERE user_id = ?",
            System.currentTimeMillis() - signedInSecondsAgo * 1000L,
            id,
        )
        return phone
    }

    private companion object {

        const val NEW_PASSWORD = "pebbles under the old ferns"
    }
}
