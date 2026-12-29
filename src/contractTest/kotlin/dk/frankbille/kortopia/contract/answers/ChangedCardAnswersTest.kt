package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** What the app gets after something changed. Everything happens before the tests, which only read. */
class ChangedCardAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    private lateinit var afterAChange: Answer
    private lateinit var afterARemovedCard: Answer
    private lateinit var afterARemovedSet: Answer
    private lateinit var afterACardCameBack: Answer

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        phone = server.administrator()

        afterAChange = whatComesAfter("cards", MossHollow.fernling + ("rarity" to "Rare"))
        afterARemovedCard = whatComesAfter("cards", removed("en/moss1-002"))
        deliverer.deliver("/ingest/cards", listOf(removed("ja/koke1-001"))).expect(200)
        afterARemovedSet = whatComesAfter("sets", removed("ja/koke1"))
        afterACardCameBack = whatComesAfter("cards", MossHollow.fernling)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun removed(id: String) =
        mapOf("id" to id, "removed" to true)

    private fun whatComesAfter(
        kind: String,
        line: Map<String, Any?>,
    ): Answer {
        val cursor = phone.get("/changes/cards").text("cursor")
        deliverer.deliver("/ingest/$kind", listOf(line)).expect(200)
        return phone.get("/changes/cards?cursor=$cursor")
    }

    @Test
    fun `only the card that changed comes`() {
        kept.compare("cards/changes-changed-card", afterAChange)
    }

    @Test
    fun `a removed card is named`() {
        kept.compare("cards/changes-removed-card", afterARemovedCard)
    }

    @Test
    fun `a removed set is named`() {
        kept.compare("cards/changes-removed-set", afterARemovedSet)
    }

    @Test
    fun `a card that came back is an ordinary card again`() {
        kept.compare("cards/changes-card-came-back", afterACardCameBack)
    }

    @Test
    fun `removed ones never come the first time`() {
        kept.compare("cards/changes-first-time-after-removals", phone.get("/changes/cards"))
    }

    @Test
    fun `a removed set isn't found`() {
        kept.compare("cards/set-removed", phone.get("/sets/ja/koke1"))
    }

    @Test
    fun `a removed card isn't found`() {
        kept.compare("cards/card-removed", phone.get("/cards/ja/koke1-001"))
    }
}
