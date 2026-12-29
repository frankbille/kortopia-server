package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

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
