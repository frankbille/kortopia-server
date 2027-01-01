package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.Slabs
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** What the program that delivers is told about prices for graded cards. Each test has a source of its own. */
class GradedPriceDeliveryAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        deliverer.deliver("/ingest/cards", listOf(mapOf("id" to "ja/koke1-001", "removed" to true))).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun price(
        market: Int? = 100,
        grading: Map<String, String> = Slabs.PSA_9,
        card: String = "en/moss1-001",
        version: String = "normal",
    ) =
        Slabs.price(card, grading, market = market, version = version)

    private fun deliver(
        source: String,
        day: String,
        vararg lines: Any,
    ): Answer =
        deliverer.deliver(Slabs.address(day, source), lines.toList())

    private fun saved(source: String): Any? =
        server.database.value("SELECT COUNT(*) FROM graded_price_series WHERE source = ?", source)

    @Test
    fun `it says how many were added, changed and unchanged`() {
        deliver("counted", "2024-06-10", price(), price(grading = Slabs.PSA_10)).expect(200)

        val answer = deliver(
            "counted",
            "2024-06-10",
            price(),
            price(120, Slabs.PSA_10),
            price(grading = Slabs.CGC_PRISTINE),
        )

        kept.compare("delivery/graded-prices-saved", answer)
    }

    @Test
    fun `the same day twice changes nothing`() {
        deliver("twice", "2024-06-10", price()).expect(200)

        val again = deliver("twice", "2024-06-10", price())

        kept.compare("delivery/graded-prices-same-again", again)
    }

    @Test
    fun `every way a line can be refused`() {
        val bad = arrayOf<Any>(
            "not JSON",
            price() - "card",
            price() + ("card" to "moss1-001"),
            price() - "version",
            price() - "company",
            price() + ("company" to "moss"),
            price() + ("company" to "PSA"),
            price() - "grade",
            price() + ("grade" to "9.5"),
            price() + ("grade" to 9),
            price() + ("number" to "00000001"),
            price() + ("market" to 12.5),
            price(-1),
            price(card = "en/moss1-999"),
            price(card = "ja/koke1-001"),
            price(version = "twin"),
            price(version = "twin"),
        )
        val good = (1..170).map { price(version = "v$it") }

        val answer = deliver("refused", "2024-06-10", *bad, *good.toTypedArray())

        kept.compare("delivery/graded-prices-refused-lines", answer)
    }

    @Test
    fun `nothing is saved when too many are refused`() {
        val answer = deliver("many", "2024-06-10", price(), "not JSON")

        kept.compare("delivery/graded-prices-too-many-refused", answer)
        assertThat(saved("many")).isEqualTo(0L)
    }

    @Test
    fun `nothing is saved of a strict delivery with a refused line`() {
        val lines = (1..20).map { price(version = "v$it") } + "not JSON"

        val answer = deliverer.deliver(Slabs.address("2024-06-10", "strict") + "&strict=true", lines)

        kept.compare("delivery/graded-prices-strict", answer)
        assertThat(saved("strict")).isEqualTo(0L)
    }

    @Test
    fun `a source with other characters`() {
        val answer = deliver("Slab_Sales", "2024-06-10", price())

        kept.compare("delivery/graded-prices-wrong-source", answer)
    }

    @Test
    fun `a currency that isn't three capital letters`() {
        val answer = deliverer.deliver(Slabs.address("2024-06-10", currency = "usd"), listOf(price()))

        kept.compare("delivery/graded-prices-wrong-currency", answer)
    }

    @Test
    fun `without a day`() {
        val answer = deliverer.deliver("/ingest/graded-prices?source=slabsales&currency=USD", listOf(price()))

        kept.compare("delivery/graded-prices-without-day", answer)
    }

    @Test
    fun `more than 500,000 lines`() {
        val lines = RawDelivery.gzip(ByteArray(500_001) { '\n'.code.toByte() })

        val answer = RawDelivery.send(deliverer, Slabs.address("2024-06-10"), lines, encoding = "gzip")

        kept.compare("delivery/graded-prices-too-many-lines", answer)
    }
}
