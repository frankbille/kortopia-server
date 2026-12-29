package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** Where the user is signed in. */
class MySessionsAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class TheList {

        @Test
        fun `the last used comes first`() {
            val phone = server.newUser("eja")
            signInOn("eja", "Old tablet")
            signInOn("eja", "New tablet")
            setTimes("Old tablet", signedInAt = 1717000000000, lastUsedAt = 1718000000000)
            setTimes("New tablet", signedInAt = 1717500000000, lastUsedAt = 1717600000000)

            val answer = phone.get("/me/sessions")

            kept.compare("people/sessions", answer)
            assertThat(answer.json.get("sessions").values().map { it.get("device").asString() })
                .containsExactly("eja's phone", "Old tablet", "New tablet")
        }
    }

    @Nested
    inner class EndingThem {

        @Test
        fun `all others can be ended`() {
            val phone = server.newUser("flora")
            val tablet = signInOn("flora", "Tablet")

            kept.compare("people/sessions-ended", phone.delete("/me/sessions"))

            phone.get("/me").expect(200)
            tablet.get("/me").expect(401)
        }

        @Test
        fun `one can be ended`() {
            val phone = server.newUser("gry")
            val tablet = signInOn("gry", "Tablet")

            val id = idOfSession(phone, "Tablet")
            kept.call(id, "the tablet's session")

            val answer = phone.delete("/me/sessions/$id")

            kept.compare("people/session-ended", answer)
            tablet.get("/me").expect(401)
            phone.get("/me").expect(200)
        }

        @Test
        fun `one that does not exist is not found`() {
            val phone = server.newUser("hanne")

            val answer = phone.delete("/me/sessions/00000000-0000-1000-8000-000000000001")

            kept.compare("people/session-not-found", answer)
        }

        @Test
        fun `another user's session is not found and goes on`() {
            val phone = server.newUser("ida")
            val other = server.newUser("jonna")

            val answer = phone.delete("/me/sessions/${idOfSession(other, "jonna's phone")}")

            kept.compare("people/session-of-another", answer)
            other.get("/me").expect(200)
        }
    }

    private fun signInOn(
        username: String,
        device: String,
    ): Client =
        server.anonymous().signIn(username, TestServer.PASSWORD, device)

    private fun idOfSession(
        phone: Client,
        device: String,
    ): String =
        phone.get("/me/sessions").json.get("sessions")
            .single { it.get("device").asString() == device }
            .get("id")
            .asString()

    private fun setTimes(
        device: String,
        signedInAt: Long,
        lastUsedAt: Long,
    ) {
        server.database.update(
            "UPDATE session SET signed_in_at = ?, last_used_at = ? WHERE device = ?",
            signedInAt,
            lastUsedAt,
            device,
        )
    }
}
