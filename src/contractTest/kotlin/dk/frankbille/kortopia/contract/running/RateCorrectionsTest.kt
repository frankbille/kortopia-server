package dk.frankbille.kortopia.contract.running

import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PretendBank
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDate

/**
 * What the server believes of the bank's file when it has two days already. It asks one minute after it has started,
 * and the days are long ago, so there is always a newer one to ask for.
 */
class RateCorrectionsTest {

    private val olderFarOffBank = bank(older = rates(usd = "12.5"), newest = SECOND, next = SECOND)
    private val jumpBank = bank(older = rates(usd = "1.26"), newest = CORRECTED, next = rates(usd = "12.5"))
    private val missingBank = bank(older = FIRST, newest = CORRECTED, next = mapOf("USD" to "1.25"))

    /** Nothing shows that it has read the file, so it starts before the others: they are done after it. */
    private val olderFarOff = server(olderFarOffBank)
    private val jump = server(jumpBank)
    private val missing = server(missingBank)

    @BeforeAll
    fun waitForTheMinute() {
        for (server in listOf(jump, missing)) {
            server.waitUntil("the newest day is corrected", within = Duration.ofMinutes(3)) {
                saved(server)[1] == CORRECTED_AS_SAVED
            }
        }
        olderFarOff.waitUntil("the bank is asked", within = Duration.ofMinutes(3)) {
            olderFarOffBank.requests.isNotEmpty()
        }
    }

    @AfterAll
    fun stop() {
        listOf(olderFarOff, jump, missing).forEach(TestServer::close)
        listOf(olderFarOffBank, jumpBank, missingBank).forEach(PretendBank::close)
    }

    @Test
    fun `nothing is saved when an older day is far from what is known`() {
        assertThat(saved(olderFarOff)).containsExactly(FIRST_AS_SAVED, SECOND_AS_SAVED)
    }

    @Test
    fun `an older day that differs a little stays as it was, and the newest day is replaced`() {
        assertThat(saved(jump).take(2)).containsExactly(FIRST_AS_SAVED, CORRECTED_AS_SAVED)
    }

    @Test
    fun `a new day where a rate jumps isn't saved`() {
        assertThat(saved(jump)).hasSize(2)
    }

    @Test
    fun `a new day without the Danish krone isn't saved`() {
        assertThat(saved(missing)).containsExactly(FIRST_AS_SAVED, CORRECTED_AS_SAVED)
    }

    private fun server(bank: PretendBank): TestServer {
        val server = TestServer(
            settings = mapOf("KORTOPIA_EXCHANGE_RATES" to "true", "KORTOPIA_EXCHANGE_RATES_URL" to bank.address),
        )
        server.database.update(
            "INSERT INTO exchange_rate (day, rates) VALUES (?, ?), (?, ?)",
            DAYS[0].toEpochDay().toInt(),
            FIRST_AS_SAVED,
            DAYS[1].toEpochDay().toInt(),
            SECOND_AS_SAVED,
        )
        return server
    }

    private fun bank(
        older: Map<String, String>,
        newest: Map<String, String>,
        next: Map<String, String>,
    ): PretendBank =
        PretendBank(mapOf(DAYS[0].toString() to older, DAYS[1].toString() to newest, DAYS[2].toString() to next))

    private fun saved(server: TestServer): List<Any?> =
        server.database.rows("SELECT rates FROM exchange_rate ORDER BY day").map { it["rates"] }

    private companion object {

        val DAYS = listOf("2024-06-10", "2024-06-11", "2024-06-12").map(LocalDate::parse)

        val FIRST = rates(usd = "1.25")
        val SECOND = rates(usd = "1.2512")
        val CORRECTED = rates(usd = "1.2519")

        const val FIRST_AS_SAVED = """{"DKK":7.5012,"EUR":1,"USD":1.25}"""
        const val SECOND_AS_SAVED = """{"DKK":7.5012,"EUR":1,"USD":1.2512}"""
        const val CORRECTED_AS_SAVED = """{"DKK":7.5012,"EUR":1,"USD":1.2519}"""

        fun rates(usd: String): Map<String, String> =
            mapOf("USD" to usd, "DKK" to "7.5012")
    }
}
