package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import dk.frankbille.kortopia.contract.world.Slabs
import dk.frankbille.kortopia.contract.world.ValuedPortfolio
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/**
 * An app from before there were prices for graded copies is out, and gets what it always got: every answer is the same
 * text after such prices have come, changed and gone, also the cursors in them.
 */
class AppFromBeforeGradedPricesTest {

    private val server = TestServer()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `nothing it is sent is another when prices for its graded copies come, change and go`() {
        ValuedPortfolio.deliver(server)
        val phone = server.newUser("ragna")
        ValuedPortfolio.fill(server, phone)
        grade(phone)
        val deliverer = server.newDeliverer("Slab delivery")
        val requests = requestsOfTheOldApp(phone)
        val before = requests.map { said(it()) }
        val priceCursor = phone.get("/changes/prices").text("cursor")
        val valueCursor = phone.get("/portfolio/values").text("cursor")

        // Also a day before there was any ordinary price.
        deliver(deliverer, "2024-06-01", Slabs.price(PEBBLIT, Slabs.PSA_9, market = 4000))
        deliver(
            deliverer,
            "2024-06-10",
            Slabs.price(PEBBLIT, Slabs.PSA_9, market = 4200),
            Slabs.price(PEBBLIT, Slabs.PSA_10, market = 15_000),
            Slabs.price(FERNLING, Slabs.CGC_PRISTINE, low = 900),
        )
        deliver(deliverer, "2024-06-11", Slabs.price(PEBBLIT, Slabs.PSA_9, market = 4300))
        deliver(deliverer, "2024-06-11", Slabs.price(PEBBLIT, Slabs.PSA_9, market = 4350))
        deliver(deliverer, "2024-06-12", Slabs.price(PEBBLIT, Slabs.PSA_9))
        deliver(deliverer, "2024-06-13", Slabs.price(PEBBLIT, Slabs.PSA_9, market = 4000))

        theNewAppSeesThem(phone)
        requests.map { said(it()) }.zip(before).forEach { (after, was) -> assertThat(after).isEqualTo(was) }
        val prices = phone.get("/changes/prices?cursor=$priceCursor").expect(200)
        assertThat(prices.json.get("prices")).isEmpty()
        assertThat(prices.text("cursor")).isEqualTo(priceCursor)
        val values = phone.get("/portfolio/values?cursor=$valueCursor").expect(200)
        assertThat(values.json.get("days")).isEmpty()
        assertThat(values.text("cursor")).isEqualTo(valueCursor)
    }

    private fun grade(phone: Client) {
        PhoneChanges.sync(
            phone,
            PhoneChanges.change(20, 1, "grading" to Slabs.PSA_9, "at" to PhoneChanges.JUNE_TENTH_AT_NOON),
            PhoneChanges.change(21, 3, "grading" to Slabs.CGC_PRISTINE, "at" to PhoneChanges.JUNE_ELEVENTH_AT_NOON),
        ).expect(200)
        server.waitUntilWorkedOut()
    }

    private fun deliver(
        deliverer: Client,
        day: String,
        vararg lines: Any,
    ) {
        Slabs.deliver(deliverer, day, *lines)
        server.waitUntilWorkedOut()
    }

    /** So that the test doesn't pass only because nothing happened. */
    private fun theNewAppSeesThem(phone: Client) {
        val prices = phone.get(Slabs.PRICES).expect(200).json.get("prices").toList()
        assertThat(prices.map { "${it.get("card").asString()} ${it.get("grade").asString()} ${it.get("market")}" })
            .containsExactlyInAnyOrder("$PEBBLIT 9 4000", "$PEBBLIT 10 15000", "$FERNLING pristine-10 null")
        val graded = phone.get(Slabs.VALUES).expect(200).json.get("days").toList()
            .flatMap { day -> day.get("graded").toList() }
        assertThat(graded).isNotEmpty()
        assertThat(graded).anySatisfy { assertThat(it.get("value").asLong()).isGreaterThan(4000) }
    }

    /**
     * Everything such an app asks for, with the cursors it has now: of one that has everything, and of one that is in the
     * middle of the pages.
     */
    private fun requestsOfTheOldApp(phone: Client): List<() -> Answer> {
        val addresses = mutableListOf(
            "/server",
            "/changes/cards",
            "/changes/prices",
            "/changes/prices?language=en",
            "/changes/prices?language=en&language=ja",
            "/cards/en/moss1-001/prices",
            "/cards/en/moss1-002/prices",
            "/cards/en/moss1-001/prices/history?from=2024-01-01",
            "/cards/en/moss1-002/prices/history?from=2024-01-01",
            "/sets/en/moss1/prices",
            "/portfolio/values",
        )
        for (feed in listOf("/changes/cards", "/changes/prices", "/changes/prices?language=en", "/portfolio/values")) {
            val and = if ('?' in feed) "&" else "?"
            val last = phone.get(feed).expect(200).text("cursor")
            addresses += "$feed${and}cursor=$last"
            var path = "$feed${and}limit=2"
            var pages = 0
            while (true) {
                addresses += path
                val page = phone.get(path).expect(200)
                if (!page.json.get("more").asBoolean()) {
                    break
                }
                check(++pages < 100) { "The pages of $feed never end" }
                path = "$feed${and}limit=2&cursor=${page.text("cursor")}"
            }
        }
        val whole = phone.post("/portfolio/sync", mapOf("changes" to emptyList<Any>())).expect(200)
        val firstPage = phone.post("/portfolio/sync", mapOf("changes" to emptyList<Any>(), "limit" to 2)).expect(200)
        val syncs = listOf(
            mapOf("changes" to emptyList<Any>()),
            mapOf("changes" to emptyList<Any>(), "cursor" to whole.text("cursor")),
            mapOf("changes" to emptyList<Any>(), "limit" to 2),
            mapOf("changes" to emptyList<Any>(), "limit" to 2, "cursor" to firstPage.text("cursor")),
        )
        val lookup = mapOf("ids" to listOf(PEBBLIT, FERNLING, "ja/koke1-001"))
        return addresses.map { address -> { phone.get(address) } } +
            syncs.map { body -> { phone.post("/portfolio/sync", body) } } +
            listOf<() -> Answer> { phone.post("/prices/lookup", lookup) }
    }

    private fun said(answer: Answer): String =
        "${answer.request}\n${answer.status} ${answer.header("ETag")}\n${answer.expect(200).text}"

    private companion object {

        const val PEBBLIT = "en/moss1-001"
        const val FERNLING = "en/moss1-002"
    }
}
