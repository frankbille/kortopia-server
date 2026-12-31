package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.card.index.CardIndexService
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.concurrent.thread

/** A correction and a delivery at the same moment: neither may be lost, and the search index stays right. */
class CardCorrectionConcurrentTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun cardAddress() = "/backoffice/cards/en/card/moss1-001"

    private fun saveAddress() = "${cardAddress()}/corrections"

    /** The card as the source delivers it in [round]: a new number and printed number each time. */
    private fun delivered(round: Int) =
        card(
            "en/moss1-001",
            more =
                arrayOf(
                    "name" to "Pebblit",
                    "number" to "%03d".format(round),
                    "printed" to "$round/98",
                    "versions" to listOf("normal"),
                    "rarity" to "Common",
                    "position" to 1,
                ),
        )

    @Test
    fun `a correction and a delivery at the same moment lose neither, and the index stays right`() {
        sync.sets(set("en/moss1", "name" to "Moss Hollow", "official" to 98))
        sync.cards(delivered(1))
        val browser = Backoffice.signedIn()
        val anna = server.signedIn("anna")

        for (round in 2..25) {
            val form = browser.get(cardAddress()).form(saveAddress()).toMutableMap()
            form["rarity"] = "Rare$round"
            val delivery = thread(name = "delivery") { sync.cards(delivered(round)) }
            val answer = browser.post(saveAddress(), form)
            delivery.join()

            assertThat(answer.status).describedAs("round $round: ${answer.text}").isEqualTo(303)
            // The search index is right after every round, not only at the end.
            assertThat(server.bean<CardIndexService>().check()).describedAs("index after round $round").isZero()
            // The card is the last delivery, with the last correction on top.
            val card = anna.get("/cards/en/moss1-001").json
            assertThat(card.get("number").asString()).describedAs("round $round").isEqualTo("%03d".format(round))
            assertThat(card.get("rarity").asString()).describedAs("round $round").isEqualTo("Rare$round")
        }

        // The delivery still says what it delivered, without the correction.
        val ingest = sync.get("/ingest/cards")
        assertThat(ingest.text).contains("\"rarity\":\"Common\"").contains("\"number\":\"025\"")
    }

    @Test
    fun `a no-op save while a delivery comes in makes no correction`() {
        sync.sets(set("en/moss1", "name" to "Moss Hollow", "official" to 98))
        sync.cards(delivered(1))
        val browser = Backoffice.signedIn()

        // The page is opened, then the source changes the printed number, then the form is saved untouched.
        val page = browser.get(cardAddress())
        val form = page.form(saveAddress())
        sync.cards(delivered(2))

        val answer = browser.post(saveAddress(), form)

        assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
        assertThat(answer.location).isEqualTo("${cardAddress()}?done=nothing-changed")
        assertThat(
            server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM card_correction", Long::class.java),
        ).isZero()
        // The card follows the delivery, in every field.
        val card =
            server.jdbcTemplate.queryForObject(
                "SELECT body FROM card WHERE id = 'en/moss1-001'",
                String::class.java,
            )
        assertThat(card).contains("\"printed\":\"2/98\"")
    }
}
