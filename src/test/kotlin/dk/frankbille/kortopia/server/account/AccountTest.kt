package dk.frankbille.kortopia.server.account

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.user.UserService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration

class AccountTest {

    private val server = Server.shared

    private val password = "seven green teapots"

    @BeforeEach
    fun reset() {
        server.reset()
        server.createUser("mira", password = password)
    }

    private fun canSignIn(password: String) =
        server
            .anonymous()
            .post(
                "/auth/sign-in",
                mapOf("login" to "mira", "password" to password, "device" to "x"),
            ).status ==
            200

    @Nested
    inner class Passwords {

        @Test
        fun `changes the password, and ends the other sessions`() {
            val phone = server.signedIn("mira")
            val tablet = server.signedIn("mira")

            assertThat(
                phone.put("/me/password", mapOf("current" to "wrong one", "new" to "eight blue kettles")).status,
            ).isEqualTo(403)
            assertThat(phone.put("/me/password", mapOf("new" to "eight blue kettles")).status).isEqualTo(403)
            assertThat(
                phone.put("/me/password", mapOf("current" to password, "new" to "eight blue kettles")).status,
            ).isEqualTo(204)
            assertThat(phone.get("/me").status).isEqualTo(200)
            assertThat(tablet.get("/me").status).isEqualTo(401)
            assertThat(canSignIn("eight blue kettles")).isTrue()
            assertThat(canSignIn(password)).isFalse()
        }

        @Test
        fun `a new key that somebody else asked for ends with the old password`() {
            for (endSessions in listOf<(Client) -> Answer>(
                { it.put("/me/password", mapOf("current" to password, "new" to "eight blue kettles")) },
                { it.delete("/me/sessions") },
            )) {
                server.reset()
                val mira = server.signedIn("mira")
                val stolen = Client(server, mira.post("/auth/renew")["key"].asString())
                assertThat(endSessions(mira).status).isEqualTo(204)
                assertThat(stolen.get("/me").status).isEqualTo(401)
                assertThat(mira.get("/me").status).isEqualTo(200)
            }
        }

        @Test
        fun `refuses passwords that are easy to guess`() {
            val me = server.signedIn("mira")
            for (guess in listOf(
                "password123",
                "Kortopia2030",
                "aaaaaaaaaaaa",
                "1234567890",
                "qwertyuiop",
                "P@ssw0rd!!",
                "ababababab",
            )) {
                assertThat(
                    me.put("/me/password", mapOf("current" to password, "new" to guess)).status,
                ).describedAs(guess).isEqualTo(400)
            }

            assertThat(
                me.put("/me/password", mapOf("current" to password, "new" to "short"), wrong = true)["code"].asString(),
            ).isEqualTo("bad_password")
        }

        @Test
        fun `stops guessing the password from a phone that was left unlocked`() {
            val me = server.signedIn("mira")
            repeat(10) { assertThat(me.post("/me/delete", mapOf("password" to "guess $it")).status).isEqualTo(403) }
            assertThat(me.post("/me/delete", mapOf("password" to password)).status).isEqualTo(429)
        }
    }

    @Nested
    inner class Sessions {

        @Test
        fun `sees and ends sessions, but never those of others`() {
            val phone = server.signedIn("mira", "iPhone")
            val tablet = server.signedIn("mira", "iPad")
            val other = server.signedIn("other")
            val sessions = phone.get("/me/sessions")["sessions"].toList()

            assertThat(sessions.map { it.get("device").asString() }).containsExactlyInAnyOrder("iPhone", "iPad")
            assertThat(sessions.single { it.get("current").asBoolean() }.get("device").asString()).isEqualTo("iPhone")

            val ipad = sessions.single { !it.get("current").asBoolean() }.get("id").asString()
            assertThat(other.delete("/me/sessions/$ipad").status).isEqualTo(404)
            assertThat(tablet.get("/me").status).isEqualTo(200)
            assertThat(phone.delete("/me/sessions/$ipad").status).isEqualTo(204)
            assertThat(tablet.get("/me").status).isEqualTo(401)

            val third = server.signedIn("mira")
            assertThat(phone.delete("/me/sessions").status).isEqualTo(204)
            assertThat(third.get("/me").status).isEqualTo(401)
            assertThat(phone.get("/me").status).isEqualTo(200)
            assertThat(other.get("/me").status).isEqualTo(200)
        }

        @Test
        fun `a user keeps the 50 sessions that were used last`() {
            val first = server.signedIn("mira")
            val last: List<Client> =
                (1..50).map {
                    server.clock.forward(Duration.ofMinutes(1))
                    server.signedIn("mira")
                }

            assertThat(first.get("/me").status).isEqualTo(401)
            assertThat(last.first().get("/me").status).isEqualTo(200)
        }
    }

    @Nested
    inner class DeletingTheUser {

        @Test
        fun `deletes the user and everything about them`() {
            val me = server.signedIn("mira")
            val id = me.get("/me")["id"].asString()

            assertThat(me.post("/me/delete", emptyMap<String, String>()).status).isEqualTo(403)
            assertThat(me.post("/me/delete", mapOf("password" to password)).status).isEqualTo(204)
            assertThat(me.get("/me").status).isEqualTo(401)

            for (table in listOf("session", "identity", "portfolio_copy", "portfolio_change")) {
                assertThat(server.jdbcTemplate.queryForList("SELECT * FROM $table WHERE user_id = ?", id)).isEmpty()
            }
            assertThat(server.bean<UserService>().findUserByLogin("mira")).isNull()
        }

        @Test
        fun `without a password, what can't be undone needs a fresh sign-in`() {
            val me = server.signedIn("nopassword")
            server.clock.forward(Duration.ofMinutes(11))

            assertThat(me.post("/me/delete", emptyMap<String, String>())["code"].asString()).isEqualTo("sign_in_again")
            assertThat(
                me.put("/me/password", mapOf("new" to "eight blue kettles"))["code"].asString(),
            ).isEqualTo("sign_in_again")
            assertThat(
                server.signedIn("nopassword").put("/me/password", mapOf("new" to "eight blue kettles")).status,
            ).isEqualTo(204)
        }

        @Test
        fun `the only administrator can't disappear`() {
            val admin = server.admin()
            assertThat(
                admin.post("/me/delete", mapOf("password" to Server.PASSWORD))["code"].asString(),
            ).isEqualTo("last_administrator")
            assertThat(admin.get("/me").status).isEqualTo(200)
        }
    }
}
