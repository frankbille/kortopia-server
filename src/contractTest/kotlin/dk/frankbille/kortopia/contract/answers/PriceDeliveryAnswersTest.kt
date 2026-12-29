package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** What the program that delivers is told about prices. Each test has a source of its own. */
class PriceDeliveryAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        deliverer.deliver("/ingest/cards", listOf(mapOf("id" to "ja/koke1-001", "removed" to true))).expect(200)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun price(
        market: Int? = 100,
        version: String = "normal",
        card: String = "en/moss1-001",
    ) =
        MossHollow.price(card, version, market = market)

    private fun deliver(
        source: String,
        day: String,
        vararg lines: Any,
    ): Answer =
        deliverer.deliver(MossHollow.pricesAddress(day, source), lines.toList())

    private fun history(source: String): List<String> =
        phone.get("/cards/en/moss1-001/prices/history?from=2024-01-01")
            .expect(200)
            .json.get("series").toList()
            .filter { it.get("source").asString() == source }
            .flatMap { it.get("points").toList() }
            .map { "${it.get("day").asString()} ${it.get("market")}" }

    @Nested
    inner class Saved {

        @Test
        fun `it says how many were added, changed and unchanged`() {
            deliver("counted", "2024-06-10", price(), price(version = "reverse")).expect(200)

            val answer = deliver("counted", "2024-06-10", price(), price(120, "reverse"), price(version = "holo"))

            kept.compare("delivery/prices-saved", answer)
        }

        @Test
        fun `the same day twice changes nothing, and no phone hears of it`() {
            deliver("twice", "2024-06-10", price()).expect(200)
            val cursor = phone.get("/changes/prices").text("cursor")

            val again = deliver("twice", "2024-06-10", price())

            kept.compare("delivery/prices-same-again", again)
            assertThat(phone.get("/changes/prices?cursor=$cursor").text("cursor")).isEqualTo(cursor)
        }

        @Test
        fun `the same day again with another amount corrects it`() {
            deliver("corrected", "2024-06-10", price(100)).expect(200)

            val answer = deliver("corrected", "2024-06-10", price(200)).expect(200)

            assertThat(answer.json.get("changed").asInt()).isEqualTo(1)
            assertThat(history("corrected")).containsExactly("2024-06-10 200")
        }

        @Test
        fun `an older day corrects only the history`() {
            deliver("older", "2024-06-10", price(100)).expect(200)
            val cursor = phone.get("/changes/prices").text("cursor")

            deliver("older", "2024-06-01", price(50)).expect(200)

            assertThat(history("older")).containsExactly("2024-06-01 50", "2024-06-10 100")
            assertThat(phone.get("/changes/prices?cursor=$cursor").json.get("prices").isEmpty).isTrue()
        }

        @Test
        fun `a line without amounts says that there is no price any more`() {
            deliver("gone", "2024-06-10", price(100)).expect(200)

            deliver("gone", "2024-06-11", price(market = null)).expect(200)

            assertThat(history("gone")).containsExactly("2024-06-10 100", "2024-06-11 null")
        }

        @Test
        fun `tomorrow is a day that can be delivered`() {
            val tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1)

            deliver("early", tomorrow.toString(), price()).expect(200)
        }
    }

    @Nested
    inner class NotSaved {

        @Test
        fun `every way a line can be refused`() {
            val bad = arrayOf<Any>(
                "not JSON",
                mapOf("version" to "normal"),
                mapOf("card" to "moss1-001", "version" to "normal"),
                mapOf("card" to "en/moss1-001"),
                price() + ("colour" to "green"),
                price() + ("market" to 12.5),
                price() + ("market" to "12"),
                price(-1),
                price() + ("low" to 2_000_000_001L),
                price(version = "x".repeat(101)),
                price(version = "new\nline"),
                price(card = "en/moss1-999"),
                price(card = "ja/koke1-001"),
                price(version = "twin"),
                price(version = "twin"),
            )
            val good = (1..150).map { price(2_000_000_000, version = "v$it") }

            val answer = deliver("refused", "2024-06-10", *bad, *good.toTypedArray())

            kept.compare("delivery/prices-refused-lines", answer)
        }

        @Test
        fun `nothing is saved when too many are refused`() {
            val answer = deliver("many", "2024-06-10", price(), "not JSON")

            kept.compare("delivery/prices-too-many-refused", answer)
            assertThat(history("many")).isEmpty()
        }

        @Test
        fun `nothing is saved of a strict delivery with a refused line`() {
            val lines = (1..20).map { price(version = "v$it") } + "not JSON"

            val answer = deliverer.deliver(MossHollow.pricesAddress("2024-06-10", "strict") + "&strict=true", lines)

            kept.compare("delivery/prices-strict", answer)
            assertThat(history("strict")).isEmpty()
        }
    }

    @Nested
    inner class Refused {

        private fun send(address: String): Answer =
            deliverer.deliver("/ingest/prices$address", listOf(price()))

        @Test
        fun `a source with other characters`() {
            val answer = send("?source=Card_Market&currency=EUR&day=2024-06-10")

            kept.compare("delivery/prices-wrong-source", answer)
        }

        @Test
        fun `a currency that isn't three capital letters`() {
            kept.compare("delivery/prices-wrong-currency", send("?source=market&currency=eur&day=2024-06-10"))
        }

        @Test
        fun `a day that isn't a day`() {
            kept.compare("delivery/prices-wrong-day", send("?source=market&currency=EUR&day=2024-06-31"))
        }

        @Test
        fun `the day after tomorrow`() {
            var today = LocalDate.now(ZoneOffset.UTC)
            var answer = send("?source=market&currency=EUR&day=${today.plusDays(2)}")
            // Midnight came in between: then it was tomorrow when the server got it.
            if (LocalDate.now(ZoneOffset.UTC) != today) {
                today = LocalDate.now(ZoneOffset.UTC)
                answer = send("?source=market&currency=EUR&day=${today.plusDays(2)}")
            }

            kept.compare("delivery/prices-future-day", answer)
        }

        @Test
        fun `without a source`() {
            kept.compare("delivery/prices-without-source", send("?currency=EUR&day=2024-06-10"))
        }

        @Test
        fun `without a currency`() {
            kept.compare("delivery/prices-without-currency", send("?source=market&day=2024-06-10"))
        }

        @Test
        fun `without a day`() {
            kept.compare("delivery/prices-without-day", send("?source=market&currency=EUR"))
        }
    }
}
