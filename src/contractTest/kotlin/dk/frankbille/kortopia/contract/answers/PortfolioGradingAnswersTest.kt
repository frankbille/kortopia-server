package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import dk.frankbille.kortopia.contract.world.ValuedPortfolio
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** Copies that a company has graded. All numbers of slabs are invented. */
class PortfolioGradingAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `copies are added with a grading, with and without the number`() {
        val phone = newPhone("runa", "Runa")

        val answer = PhoneChanges.sync(
            phone,
            PhoneChanges.add(change = 1, copy = 1) + ("grading" to PSA_9) + ("condition" to "good"),
            PhoneChanges.add(change = 2, copy = 2) + ("grading" to CGC_PRISTINE),
        )

        kept.compare("portfolio/sync-grading-add", answer)
    }

    @Test
    fun `an app that does not know about gradings changes a graded copy`() {
        val phone = newPhone("signe", "Signe")
        val cursor = cursorWithGradedCopy(phone)

        val answer = PhoneChanges.syncFrom(phone, cursor, PhoneChanges.change(2, 1, "condition" to "played"))

        kept.compare("portfolio/sync-grading-stays", answer)
    }

    @Test
    fun `a grading is taken away`() {
        val phone = newPhone("thyra", "Thyra")
        val cursor = cursorWithGradedCopy(phone)

        val answer = PhoneChanges.syncFrom(
            phone,
            cursor,
            PhoneChanges.change(2, 1, "grading" to mapOf("company" to "")),
        )

        kept.compare("portfolio/sync-grading-taken-away", answer)
    }

    @Test
    fun `each grading that can not be right is refused and the good ones are saved`() {
        val phone = newPhone("ulla", "Ulla")
        val wrong = listOf(
            emptyMap(),
            mapOf("grade" to "9"),
            mapOf("company" to "PSA", "grade" to "9"),
            mapOf("company" to "moss", "grade" to "9"),
            mapOf("company" to "psa"),
            mapOf("company" to "psa", "grade" to "9.5"),
            mapOf("company" to "psa", "grade" to "9", "number" to "1234"),
            mapOf("company" to "psa", "grade" to "9", "number" to "A0000001"),
            mapOf("company" to "", "grade" to "9"),
        )
        val changes = wrong.mapIndexed { index, grading -> PhoneChanges.change(100 + index, 1, "grading" to grading) }

        val answer = PhoneChanges.sync(
            phone,
            PhoneChanges.add(change = 1, copy = 1) + ("grading" to PSA_9),
            *changes.toTypedArray(),
            PhoneChanges.add(change = 2, copy = 2) + ("grading" to PSA_9),
        )

        kept.compare("portfolio/sync-grading-refused", answer)
        assertThat(answer.json.get("refused").size()).isEqualTo(wrong.size)
    }

    /** The card costs 125 on the first day. A poor copy is worth 30% of it, and a graded one all of it. */
    @Test
    fun `a graded copy counts with the whole price from the day it was graded`() {
        ValuedPortfolio.deliver(server)
        val phone = newPhone("vibe", "Vibe")
        val poor = "condition" to "poor"

        PhoneChanges.sync(
            phone,
            PhoneChanges.add(change = 1, copy = 1) + poor + ("grading" to PSA_9),
            PhoneChanges.add(change = 2, copy = 2) + poor,
            PhoneChanges.change(3, 2, "grading" to PSA_9, "at" to PhoneChanges.JUNE_ELEVENTH_AT_NOON),
        ).expect(200)
        server.waitUntilWorkedOut()

        val values = phone.get("/portfolio/values").expect(200)
        kept.compare("portfolio/values-graded", values)
        assertThat(values.json.get("days").first().get("value").asInt()).isEqualTo(125 + 38)
    }

    private fun cursorWithGradedCopy(phone: Client): String =
        PhoneChanges.sync(
            phone,
            PhoneChanges.add(change = 1, copy = 1) + ("grading" to PSA_9) + ("condition" to "good"),
        ).expect(200).text("cursor")

    private fun newPhone(
        username: String,
        name: String,
    ): Client {
        val phone = server.newUser(username)
        kept.callUser(phone.get("/me").text("id"), name)
        return phone
    }

    private companion object {

        val PSA_9 = mapOf("company" to "psa", "grade" to "9", "number" to "00000001")
        val CGC_PRISTINE = mapOf("company" to "cgc", "grade" to "pristine-10")
    }
}
