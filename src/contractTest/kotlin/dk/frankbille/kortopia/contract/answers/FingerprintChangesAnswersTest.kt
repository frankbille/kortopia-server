package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Fingerprints
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/**
 * The fingerprints that the app gets, and the list of them for the program that delivers. The tests only read, so they
 * can come in any order.
 */
class FingerprintChangesAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    /** Of a phone that got everything while Fernling still had its fingerprints. */
    private lateinit var earlierCursor: String

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        Fingerprints.deliver(deliverer)
        Fingerprints.call(kept)
        phone = server.administrator()
        earlierCursor = phone.get(Fingerprints.CHANGES).expect(200).text("cursor")
        deliverer.deliver(Fingerprints.DELIVERY, listOf(Fingerprints.removed("en/moss1-002"))).expect(200)
        // A card that is removed keeps what it has.
        deliverer.deliver("/ingest/cards", listOf(mapOf("id" to "ja/koke1-001", "removed" to true))).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `everything comes the first time`() {
        kept.compare("fingerprints/changes-first-time", phone.get(Fingerprints.CHANGES))
    }

    @Test
    fun `a page says that there is more, and the next one has it`() {
        val first = phone.get("${Fingerprints.CHANGES}&limit=1")

        kept.compare("fingerprints/changes-first-page", first)
        val cursor = first.text("cursor")
        kept.compare("fingerprints/changes-next-page", phone.get("${Fingerprints.CHANGES}&limit=1&cursor=$cursor"))
    }

    @Test
    fun `a card that no longer has any comes with an empty list`() {
        val answer = phone.get("${Fingerprints.CHANGES}&cursor=$earlierCursor")

        kept.compare("fingerprints/changes-none-left", answer)
    }

    @Test
    fun `nothing comes when nothing is new`() {
        val cursor = phone.get(Fingerprints.CHANGES).text("cursor")

        kept.compare("fingerprints/changes-nothing-new", phone.get("${Fingerprints.CHANGES}&cursor=$cursor"))
    }

    @Test
    fun `only the language that is asked for comes`() {
        kept.compare("fingerprints/changes-one-language", phone.get("${Fingerprints.CHANGES}&language=ja"))
    }

    @Test
    fun `a cursor for other languages is refused`() {
        val cursor = phone.get("${Fingerprints.CHANGES}&language=en").text("cursor")

        kept.compare("fingerprints/changes-cursor-expired", phone.get("${Fingerprints.CHANGES}&cursor=$cursor"))
    }

    @Test
    fun `a method that the server doesn't know`() {
        kept.compare("fingerprints/changes-unknown-method", phone.get("/changes/fingerprints?method=vision9-crop9"))
    }

    @Test
    fun `more in an answer than can be`() {
        kept.compare("fingerprints/changes-limit-too-high", phone.get("${Fingerprints.CHANGES}&limit=1001"))
    }

    @Test
    fun `every card that has any has a line, also removed cards`() {
        kept.compare("fingerprints/listed", deliverer.get(Fingerprints.DELIVERY))
    }

    @Test
    fun `no list for a method that the server doesn't know`() {
        val answer = deliverer.get("/ingest/fingerprints?method=vision9-crop9")

        kept.compare("fingerprints/listed-unknown-method", answer)
    }
}
