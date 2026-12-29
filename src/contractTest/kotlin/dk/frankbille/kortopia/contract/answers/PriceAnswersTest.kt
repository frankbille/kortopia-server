package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What the app gets about prices. The tests only read. */
class PriceAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        MossHollow.deliverPrices(deliverer)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun lookUp(ids: List<String>) =
        phone.post("/prices/lookup", mapOf("ids" to ids))

    @Nested
    inner class Changes {

        @Test
        fun `all the latest prices come the first time`() {
            kept.compare("prices/changes-first-time", phone.get("/changes/prices"))
        }

        @Test
        fun `no price comes when nothing is new`() {
            val cursor = phone.get("/changes/prices").text("cursor")

            kept.compare("prices/changes-nothing-new", phone.get("/changes/prices?cursor=$cursor"))
        }

        @Test
        fun `the prices of one language can be asked for`() {
            kept.compare("prices/changes-one-language", phone.get("/changes/prices?language=ja"))
        }

        @Test
        fun `a cursor for other languages is refused`() {
            val cursor = phone.get("/changes/prices?language=en").text("cursor")

            kept.compare("prices/changes-cursor-expired", phone.get("/changes/prices?cursor=$cursor"))
        }

        @Test
        fun `a cursor of the cards is refused`() {
            val cursor = phone.get("/changes/cards").text("cursor")

            val answer = phone.get("/changes/prices?cursor=$cursor").expect(410)

            assertThat(answer.text("code")).isEqualTo("cursor_expired")
        }

        @Test
        fun `a text that isn't a cursor is refused`() {
            kept.compare("prices/changes-not-a-cursor", phone.get("/changes/prices?cursor=nothing"))
        }

        @Test
        fun `a cursor with a key that isn't a number is refused`() {
            val cursor = CursorContent.of(phone.get("/changes/prices").text("cursor"))
            val wrong = cursor.copy(key = "x").written()

            kept.compare("prices/changes-cursor-wrong-key", phone.get("/changes/prices?cursor=$wrong"))
        }

        @Test
        fun `the limit has to be at least one`() {
            kept.compare("prices/changes-limit-zero", phone.get("/changes/prices?limit=0"))
        }
    }

    @Nested
    inner class OneByOne {

        private val pages by lazy { Pages.oneByOne(phone, "/changes/prices") }

        @Test
        fun `a page says that there is more`() {
            kept.compare("prices/changes-first-page", pages.first())
        }

        @Test
        fun `the cursor says where in a change the page ended`() {
            val positions = pages.map { CursorContent.of(it.text("cursor")) }.map { "${it.change} ${it.key}" }

            assertThat(positions).containsExactly("1 3", "1 4", "3 1", "3 2", "5 ")
        }

        @Test
        fun `the pages together have every price, in the same order`() {
            val paged = pages.flatMap { page -> page.json.get("prices").toList() }

            assertThat(paged).containsExactlyElementsOf(phone.get("/changes/prices").json.get("prices").toList())
        }
    }

    @Nested
    inner class OfCards {

        @Test
        fun `many cards can be looked up`() {
            kept.compare("prices/lookup", lookUp(listOf("ja/koke1-001", "en/moss1-001", "en/moss1-999")))
        }

        @Test
        fun `more than a thousand ids are refused`() {
            kept.compare("prices/lookup-too-many", lookUp(List(1001) { "en/moss1-001" }))
        }

        @Test
        fun `a body of more than 256 KB is too large`() {
            val answer = lookUp(List(1000) { "en/" + "x".repeat(300) })

            // Refused by its length alone, before the server adds the headers that every other answer has.
            kept.compare("prices/lookup-too-large", answer, hasSecurityHeaders = false)
        }

        @Test
        fun `a set has the prices of its cards`() {
            kept.compare("prices/set", phone.get("/sets/en/moss1/prices"))
        }

        @Test
        fun `a set without prices has an empty list`() {
            kept.compare("prices/set-without-prices", phone.get("/sets/en/fern1/prices"))
        }

        @Test
        fun `a set that doesn't exist isn't found`() {
            kept.compare("prices/set-not-found", phone.get("/sets/en/moss9/prices"))
        }

        @Test
        fun `a card has a price for each version and source`() {
            kept.compare("prices/card", phone.get("/cards/en/moss1-001/prices"))
        }

        @Test
        fun `a card that doesn't exist isn't found`() {
            kept.compare("prices/card-not-found", phone.get("/cards/en/moss1-999/prices"))
        }
    }

    @Nested
    inner class History {

        private val address = "/cards/en/moss1-001/prices/history"

        @Test
        fun `all days from a day come`() {
            kept.compare("prices/history-from", phone.get("$address?from=${MossHollow.SECOND_DAY}"))
        }

        @Test
        fun `the days between two days come, with both of them`() {
            val between = "from=${MossHollow.FIRST_DAY}&to=${MossHollow.SECOND_DAY}"

            kept.compare("prices/history-from-to", phone.get("$address?$between"))
        }

        @Test
        fun `days without prices give no series`() {
            kept.compare("prices/history-empty", phone.get("$address?from=2024-01-01&to=2024-01-02"))
        }

        @Test
        fun `the first day can't be after the last`() {
            kept.compare("prices/history-from-after-to", phone.get("$address?from=2024-06-11&to=2024-06-10"))
        }

        @Test
        fun `a day has to be a day`() {
            kept.compare("prices/history-not-a-day", phone.get("$address?from=2024-06-31"))
        }

        @Test
        fun `a last day of more than a year ago needs a first day`() {
            kept.compare("prices/history-to-long-ago", phone.get("$address?to=${MossHollow.FIRST_DAY}"))
        }

        @Test
        fun `a card that doesn't exist has none`() {
            kept.compare("prices/history-card-not-found", phone.get("/cards/en/moss1-999/prices/history"))
        }
    }
}
