package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** Syncs where nothing of the request is saved. */
class PortfolioRefusedRequestAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun signIn() {
        phone = server.newUser("petrine")
        kept.callUser(phone.get("/me").text("id"), "Petrine")
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `the limit is at least 1`() {
        val answer = phone.post("/portfolio/sync", mapOf("limit" to 0, "changes" to emptyList<Any>()))

        kept.compare("portfolio/sync-limit-zero", answer)
    }

    @Test
    fun `the limit is at most 2000`() {
        val answer = phone.post("/portfolio/sync", mapOf("limit" to 2001, "changes" to emptyList<Any>()))

        kept.compare("portfolio/sync-limit-too-high", answer)
    }

    @Test
    fun `at most 5000 changes come at once`() {
        val changes = Array(5001) { PhoneChanges.restore(change = it, copy = 1) }

        kept.compare("portfolio/sync-too-many-changes", PhoneChanges.sync(phone, *changes))
    }

    @Test
    fun `a change can not be null`() {
        val answer = phone.post("/portfolio/sync", """{"changes": [null]}""")

        kept.compare("portfolio/sync-null-change", answer)
    }

    @Test
    fun `the cursor must be one from the server`() {
        val answer = PhoneChanges.syncFrom(phone, "moss", PhoneChanges.add(change = 1, copy = 1))

        kept.compare("portfolio/sync-bad-cursor", answer)
        assertThat(savedChanges()).isZero()
    }

    @Test
    fun `the changes must be there`() {
        kept.compare("portfolio/sync-without-changes", phone.post("/portfolio/sync", "{}"))
    }

    @Test
    fun `a field that is not in the contract is refused`() {
        val answer = PhoneChanges.sync(phone, PhoneChanges.add(change = 2, copy = 2) + ("note" to "shiny"))

        kept.compare("portfolio/sync-unknown-field", answer)
        assertThat(savedChanges()).isZero()
    }

    @Test
    fun `an expired cursor saves nothing`() {
        val cursor = PhoneChanges.sync(phone).expect(200).text("cursor")
        server.administrator().post("/admin/expire-cursors").expect(204)

        val answer = PhoneChanges.syncFrom(phone, cursor, PhoneChanges.add(change = 3, copy = 3))

        kept.compare("portfolio/sync-cursor-expired", answer)
        assertThat(savedChanges()).isZero()
        assertThat(server.database.value("SELECT COUNT(*) FROM portfolio_copy")).isEqualTo(0L)
    }

    @Test
    fun `a request over 8 MB is too large`() {
        val body = """{"changes": [], "cursor": "${"m".repeat(8 * 1024 * 1024)}"}"""

        kept.compare("portfolio/sync-too-large", phone.post("/portfolio/sync", body), hasSecurityHeaders = false)
    }

    private fun savedChanges(): Long =
        server.database.value("SELECT COUNT(*) FROM portfolio_change") as Long
}
