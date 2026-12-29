package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import dk.frankbille.kortopia.contract.world.ValuedPortfolio
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** Copies of one card that aren't equally worn. An app works out the same prices without a connection. */
class PortfolioConditionAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    /** The card costs 125 on the first day. One copy isn't set, and the others have a condition each. */
    @Test
    fun `each copy has the share of the price that the answer to a sync says`() {
        ValuedPortfolio.deliver(server)
        val phone = server.newUser("eskil")
        kept.callUser(phone.get("/me").text("id"), "Eskil")
        val conditions = listOf("", "mint", "near-mint", "excellent", "good", "light-played", "played", "poor")
        val changes = conditions.mapIndexed { index, condition ->
            PhoneChanges.add(change = index + 1, copy = index + 1) + ("condition" to condition)
        }

        val shares = PhoneChanges.sync(phone, *changes.toTypedArray()).expect(200).json.get("conditionShares")
        server.waitUntilWorkedOut()

        val values = phone.get("/portfolio/values").expect(200)
        kept.compare("portfolio/values-conditions", values)
        // Each copy rounded up by itself, with whole numbers only, as docs/API.md says it.
        val worth = conditions.sumOf { condition -> (125 * (shares.get(condition)?.asInt() ?: 100) + 99) / 100 }
        assertThat(values.json.get("days").first().get("value").asInt()).isEqualTo(worth)
    }
}
