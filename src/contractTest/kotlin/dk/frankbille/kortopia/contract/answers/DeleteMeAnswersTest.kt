package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.kept.keptWithoutTheSeconds
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import dk.frankbille.kortopia.contract.world.Scans
import dk.frankbille.kortopia.contract.world.ValuedPortfolio
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** A user who deletes themselves. */
class DeleteMeAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @BeforeAll
    fun deliverPrices() {
        ValuedPortfolio.deliver(server)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `everything of the user is gone`() {
        val phone = server.newUser("oda")
        val id = phone.get("/me").text("id")
        giveEverything(phone, id)
        val tables = tablesWithUsers()
        assertThat(tables)
            .contains("session", "identity", "portfolio_copy", "portfolio_copy_past", "portfolio_value")
        assertThat(tables).allSatisfy { table -> assertThat(rows(table, id)).describedAs(table).isPositive() }

        val answer = delete(phone, TestServer.PASSWORD)

        kept.compare("people/deleted", answer)
        assertThat(tables).allSatisfy { table -> assertThat(rows(table, id)).describedAs(table).isZero() }
        assertThat(server.database.value("SELECT COUNT(*) FROM app_user WHERE id = ?", id)).isEqualTo(0L)
        phone.get("/me").expect(401)
    }

    @Test
    fun `the password must be right`() {
        val phone = server.newUser("pia")

        kept.compare("people/delete-wrong-password", delete(phone, "not the password"))
        phone.get("/me").expect(200)
    }

    @Test
    fun `the only administrator stays`() {
        val phone = server.administrator()

        kept.compare("people/delete-last-administrator", delete(phone, TestServer.PASSWORD))
        phone.get("/me").expect(200)
    }

    @Test
    fun `after 10 wrong passwords the right one is refused too`() {
        val phone = server.newUser("ragna")
        repeat(10) {
            delete(phone, "not the password").expect(403)
        }

        val answer = delete(phone, TestServer.PASSWORD)

        keptWithoutTheSeconds(answer, window = 900).compare("people/delete-too-many", answer)
    }

    private fun delete(
        phone: Client,
        password: String,
    ): Answer =
        phone.post("/me/delete", mapOf("password" to password))

    /** At least one row in every table that says whose it is. */
    private fun giveEverything(
        phone: Client,
        id: String,
    ) {
        ValuedPortfolio.fill(server, phone)
        PhoneChanges.sync(phone, PhoneChanges.restore(change = 20, copy = 5)).expect(200)
        server.waitUntilWorkedOut()
        phone.post("/me/scans", Scans.scans(Scans.scan(1))).expect(200)
        phone.post("/me/scans/replays", Scans.replays(Scans.replay(1))).expect(200)
        server.database.update(
            """
            INSERT INTO identity (id, user_id, issuer, subject, provider, created_at)
            VALUES ('identity-of-oda', ?, 'https://provider.example.org', 'oda', 'main', 1718000000000)
            """.trimIndent(),
            id,
        )
        server.database.update(
            """
            INSERT INTO identity_past (user_id, issuer, subject)
            VALUES (?, 'https://provider.example.org', 'oda-before')
            """.trimIndent(),
            id,
        )
        // Only an update writes here.
        server.database.update(
            """
            INSERT INTO portfolio_condition_replaced (user_id, copy_id, until_at, was, became)
            SELECT user_id, id, 0, 'worn', '' FROM portfolio_copy WHERE user_id = ?
            """.trimIndent(),
            id,
        )
    }

    private fun tablesWithUsers(): List<String> =
        server.database
            .rows("SELECT table_name FROM information_schema.columns WHERE column_name = 'user_id' ORDER BY table_name")
            .map { it.getValue("table_name") as String }

    private fun rows(
        table: String,
        id: String,
    ): Long =
        server.database.value("SELECT COUNT(*) FROM $table WHERE user_id = ?", id) as Long
}
