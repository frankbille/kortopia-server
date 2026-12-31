package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A correction and a delivery at the same moment: neither may be lost. */
class CardCorrectionConcurrentTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun cardAddress() = "/backoffice/cards/en/card/moss1-001"

    private fun saveAddress() = "${cardAddress()}/corrections"

    private fun delivered(printed: String) =
        card(
            "en/moss1-001",
            more =
                arrayOf(
                    "name" to "Pebblit",
                    "number" to "001",
                    "printed" to printed,
                    "versions" to listOf("normal"),
                    "rarity" to "Common",
                    "position" to 1,
                ),
        )

    @Test
    fun `a correction and a delivery at the same moment lose neither`() {
        sync.sets(set("en/moss1", "name" to "Moss Hollow", "official" to 98))
        sync.cards(delivered("1/98"))
        val browser = Backoffice.signedIn()
        val anna = server.signedIn("anna")
        anna.get("/changes/cards")

        val rounds = 25
        val start = CountDownLatch(1)
        val done = CountDownLatch(2)
        val failures = ConcurrentLinkedQueue<Throwable>()

        val delivery =
            thread(name = "delivery") {
                try {
                    start.await()
                    for (round in 2..rounds) {
                        sync.cards(delivered("$round/98"))
                    }
                } catch (failure: Throwable) {
                    failures.add(failure)
                } finally {
                    done.countDown()
                }
            }
        val correction =
            thread(name = "correction") {
                try {
                    start.await()
                    for (round in 1..rounds) {
                        val page = browser.get(cardAddress())
                        val form = page.form(saveAddress()).toMutableMap()
                        form["rarity"] = "Rare$round"
                        val answer = browser.post(saveAddress(), form)
                        if (answer.status != 303) {
                            failures.add(AssertionError("save $round: status ${answer.status}: ${answer.text}"))
                        }
                    }
                } catch (failure: Throwable) {
                    failures.add(failure)
                } finally {
                    done.countDown()
                }
            }

        start.countDown()
        check(done.await(120, TimeUnit.SECONDS)) { "Not done in time" }
        delivery.join()
        correction.join()
        assertThat(failures).isEmpty()

        // The last correction is there, and so is the last delivery, in the field nobody corrected.
        val page = browser.get(cardAddress())
        assertThat(page.text).contains("Rare$rounds")
        val answer = anna.get("/changes/cards")
        val card =
            answer.json
                .get("cards")
                .values()
                .first { it.get("id").asString() == "en/moss1-001" }
        assertThat(card.get("rarity").asString()).isEqualTo("Rare$rounds")
        assertThat(card.get("printed").asString()).isEqualTo("$rounds/98")
        // The delivery still says what it delivered, without the correction.
        val ingest = sync.get("/ingest/cards")
        assertThat(ingest.text).contains("\"rarity\":\"Common\"").contains("\"printed\":\"$rounds/98\"")
    }

    @Test
    fun `a no-op save while a delivery comes in makes no correction`() {
        sync.sets(set("en/moss1", "name" to "Moss Hollow", "official" to 98))
        sync.cards(delivered("1/98"))
        val browser = Backoffice.signedIn()

        // The page is opened, then the source changes the printed number, then the form is saved untouched.
        val page = browser.get(cardAddress())
        val form = page.form(saveAddress())
        sync.cards(delivered("2/98"))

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
