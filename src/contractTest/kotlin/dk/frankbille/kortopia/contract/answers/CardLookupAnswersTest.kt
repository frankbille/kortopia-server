package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** Many cards by their ids. */
class CardLookupAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        MossHollow.deliverCards(server.newDeliverer())
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun lookUp(ids: List<Any>): Answer =
        phone.post("/cards/lookup", mapOf("ids" to ids))

    private fun idsIn(answer: Answer): List<String> =
        answer.expect(200).json.get("cards").toList().map { it.get("id").asString() }

    @Test
    fun `a card comes as in a list`() {
        kept.compare("cards/lookup", lookUp(listOf("en/moss1-001")))
    }

    @Test
    fun `many cards come, and unknown ids are left out`() {
        val answer = lookUp(listOf("en/moss1-001", "en/moss1-999", "ja/koke1-001", "en/moss1-002"))

        assertThat(idsIn(answer)).containsExactlyInAnyOrder("en/moss1-001", "ja/koke1-001", "en/moss1-002")
    }

    @Test
    fun `an id that is there twice gives one card`() {
        val answer = lookUp(listOf("en/moss1-002", "en/moss1-002"))

        assertThat(idsIn(answer)).containsExactly("en/moss1-002")
    }

    @Test
    fun `a thousand ids can be asked for`() {
        assertThat(idsIn(lookUp(List(1000) { "en/none-$it" }))).isEmpty()
    }

    @Test
    fun `more than a thousand ids are refused`() {
        kept.compare("cards/lookup-too-many", lookUp(List(1001) { "en/moss1-001" }))
    }

    @Test
    fun `a text that isn't an id is refused`() {
        kept.compare("cards/lookup-not-an-id", lookUp(listOf("moss1-001")))
    }

    @Test
    fun `the ids have to be there`() {
        kept.compare("cards/lookup-without-ids", phone.post("/cards/lookup", emptyMap<String, Any>()))
    }

    @Test
    fun `a body of more than 256 KB is too large`() {
        val answer = lookUp(List(1000) { "en/" + "x".repeat(300) })

        // Refused by its length alone, before the server adds the headers that every other answer has.
        kept.compare("cards/lookup-too-large", answer, hasSecurityHeaders = false)
    }
}
