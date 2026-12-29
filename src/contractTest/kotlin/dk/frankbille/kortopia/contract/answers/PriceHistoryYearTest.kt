package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** How far back the history goes when no first day is asked for. */
class PriceHistoryYearTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun today(): LocalDate =
        LocalDate.now(ZoneOffset.UTC)

    private fun deliverPrice(day: LocalDate) {
        val line = MossHollow.price("en/moss1-001", market = 100)
        deliverer.deliver(MossHollow.pricesAddress(day.toString()), listOf(line)).expect(200)
    }

    /** A price on the day a year before [today], and one on the day before that. */
    private fun historyOn(today: LocalDate): Answer {
        val aYearAgo = today.minusYears(1)
        deliverPrice(aYearAgo.minusDays(1))
        deliverPrice(aYearAgo)
        // The number of days in a year isn't always the same, so this day gets a name.
        kept.call(aYearAgo.toString(), "a year ago today")
        return phone.get("/cards/en/moss1-001/prices/history")
    }

    @Test
    fun `it goes a year back from today, with that day`() {
        var today = today()
        var history = historyOn(today)
        // Midnight came in between: then the answer is for another day than the prices.
        if (today() != today) {
            today = today()
            history = historyOn(today)
        }

        kept.compare("prices/history-a-year-back", history)
    }
}
