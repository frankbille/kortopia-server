package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration

/** How long the key of a session works. */
class SessionKeyAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Renewing {

        @Test
        fun `a new key comes with the user`() {
            val phone = server.newUser("nanna")

            kept.compare("people/renewed", phone.post("/auth/renew"))
        }

        @Test
        fun `the old key works until the new one is used`() {
            val old = server.newUser("oline")

            val new = renew(old)

            old.get("/me").expect(200)
            new.get("/me").expect(200)
            kept.compare("people/key-replaced", old.get("/me"))
        }

        @Test
        fun `only the last key that was asked for works`() {
            val old = server.newUser("petra")

            val first = renew(old)
            val second = renew(old)

            first.get("/me").expect(401)
            second.get("/me").expect(200)
            old.get("/me").expect(401)
        }

        @Test
        fun `the session lasts 180 days again`() {
            val phone = server.newUser("quinn")
            server.database.update(
                "UPDATE session SET expires_at = ? WHERE device = 'quinn''s phone'",
                System.currentTimeMillis() + Duration.ofDays(1).toMillis(),
            )

            val answer = phone.post("/auth/renew").expect(200)

            val saved = server.database.value("SELECT expires_at FROM session WHERE device = 'quinn''s phone'")
            assertThat(answer.json.get("expiresAt").asLong())
                .isEqualTo(saved)
                .isCloseTo(System.currentTimeMillis() + Duration.ofDays(180).toMillis(), within(180_000L))
        }
    }

    /** Somebody with a copy of the key can have asked for the new one. */
    @Nested
    inner class ANewKeyThatNobodyHasUsed {

        @Test
        fun `it is over when the password is changed`() {
            val phone = server.newUser("svend")
            val new = renew(phone)

            phone.put(
                "/me/password",
                mapOf("current" to TestServer.PASSWORD, "new" to "another horse battery staple"),
            ).expect(204)

            new.get("/me").expect(401)
            phone.get("/me").expect(200)
        }

        @Test
        fun `it is over when all other sessions are ended`() {
            val phone = server.newUser("thora")
            val new = renew(phone)

            phone.delete("/me/sessions").expect(204)

            new.get("/me").expect(401)
            phone.get("/me").expect(200)
        }
    }

    @Nested
    inner class Ending {

        @Test
        fun `signing out ends the key`() {
            val phone = server.newUser("rigmor")

            kept.compare("people/signed-out", phone.post("/auth/sign-out"))
            kept.compare("people/key-signed-out", phone.get("/me"))
        }

        @Test
        fun `a session that has passed its time is over`() {
            val phone = server.newUser("signe")

            server.database.update("UPDATE session SET expires_at = 1718000000000 WHERE device = 'signe''s phone'")

            kept.compare("people/key-expired", phone.get("/me"))
        }
    }

    private fun renew(phone: Client): Client =
        phone.withKey(phone.post("/auth/renew").expect(200).text("key"))
}
