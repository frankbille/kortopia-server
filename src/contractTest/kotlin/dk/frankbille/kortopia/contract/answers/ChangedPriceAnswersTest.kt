package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** What the app gets after new prices. Everything happens before the tests, which only read. */
class ChangedPriceAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    private lateinit var afterTheSameAmounts: Answer
    private lateinit var afterOtherAmounts: Answer
    private lateinit var afterAnOlderDay: Answer

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        MossHollow.deliverPrices(deliverer)
        phone = server.administrator()

        afterTheSameAmounts = whatComesAfter("2024-06-14", MossHollow.price("en/moss1-001", market = 145, low = 0))
        afterOtherAmounts = whatComesAfter("2024-06-15", MossHollow.price("en/moss1-001", market = 146, low = 0))
        afterAnOlderDay = whatComesAfter("2024-06-01", MossHollow.price("en/moss1-001", market = 1))
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun whatComesAfter(
        day: String,
        line: Map<String, Any>,
    ): Answer {
        val cursor = phone.get("/changes/prices").text("cursor")
        deliverer.deliver(MossHollow.pricesAddress(day), listOf(line)).expect(200)
        return phone.get("/changes/prices?cursor=$cursor")
    }

    @Test
    fun `an amount that is the same on a new day isn't sent, only the day of its source`() {
        kept.compare("prices/changes-same-amounts", afterTheSameAmounts)
    }

    @Test
    fun `only the price with another amount comes`() {
        kept.compare("prices/changes-other-amounts", afterOtherAmounts)
    }

    @Test
    fun `an older day isn't sent`() {
        kept.compare("prices/changes-older-day", afterAnOlderDay)
    }

    @Test
    fun `the price has the day of the newest delivery, also when the amounts are older`() {
        kept.compare("prices/card-after-new-days", phone.get("/cards/en/moss1-001/prices"))
    }

    @Test
    fun `an older day is in the history`() {
        val address = "/cards/en/moss1-001/prices/history?from=2024-06-01&to=2024-06-01"

        kept.compare("prices/history-older-day", phone.get(address))
    }
}
