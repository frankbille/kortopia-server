package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.ValuedPortfolio
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** A price of an older day is corrected. */
class PortfolioValuesCorrectionAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `only the days that became others come`() {
        ValuedPortfolio.deliver(server)
        val phone = server.newUser("dagmar")
        kept.callUser(phone.get("/me").text("id"), "Dagmar")
        ValuedPortfolio.fill(server, phone)
        val cursor = phone.get("/portfolio/values").expect(200).text("cursor")

        server.newDeliverer("Correction").deliver(
            MossHollow.pricesAddress(MossHollow.SECOND_DAY),
            listOf(MossHollow.price("en/moss1-001", market = 160, low = 20)),
        ).expect(200)
        server.waitUntilWorkedOut()

        kept.compare("portfolio/values-corrected", phone.get("/portfolio/values?cursor=$cursor"))
    }
}
