package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Fingerprints
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** What the program that delivers is told about fingerprints. Each test has cards of its own. */
class FingerprintDeliveryAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        val cards = (1..CARDS).map {
            mapOf("id" to "en/print-$it", "set" to "en/moss1", "name" to "Mosskin", "number" to "$it")
        }
        deliverer.deliver("/ingest/cards", cards).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun line(
        card: Int,
        vararg numbers: Int,
    ) =
        Fingerprints.line("en/print-$card", *numbers)

    @Test
    fun `it says how many cards were added, changed, unchanged and removed`() {
        deliverer.deliver(Fingerprints.DELIVERY, listOf(line(1, 1), line(2, 2), line(3, 3))).expect(200)
        val lines = listOf(line(1, 1), line(2, 2, 3), Fingerprints.removed("en/print-3"), line(4, 4))

        kept.compare("fingerprints/delivery-saved", deliverer.deliver(Fingerprints.DELIVERY, lines))
    }

    @Test
    fun `the same again changes nothing`() {
        val lines = listOf(line(5, 1), line(6, 2, 3), Fingerprints.removed("en/print-7"))
        deliverer.deliver(Fingerprints.DELIVERY, lines).expect(200)

        kept.compare("fingerprints/delivery-same-again", deliverer.deliver(Fingerprints.DELIVERY, lines))
    }

    @Test
    fun `every way a line can be refused`() {
        val good = Fingerprints.picture(1)
        fun with(
            picture: String?,
            data: String?,
        ) =
            mapOf("card" to "en/print-10", "fingerprints" to listOf(mapOf("picture" to picture, "data" to data)))
        val bad = arrayOf<Any>(
            "not JSON",
            mapOf("removed" to true),
            Fingerprints.removed("print-10"),
            Fingerprints.line("en/print-999", 1),
            line(10, 1) + ("removed" to true),
            mapOf("card" to "en/print-10"),
            line(10),
            line(10, *IntArray(11) { 1 }),
            line(10, 1) + ("colour" to "green"),
            with("moss", Fingerprints.data(1)),
            with(good, "not base64!"),
            with(good, "bW9zcw=="),
            with(good, null),
            line(11, 1),
            line(11, 1),
        )
        val others = (20..CARDS).map { line(it, 1) }

        val answer = deliverer.deliver(Fingerprints.DELIVERY, bad.toList() + others)

        kept.compare("fingerprints/delivery-refused-lines", answer)
    }

    @Test
    fun `nothing is saved when too many are refused`() {
        val answer = deliverer.deliver(Fingerprints.DELIVERY, listOf(line(12, 1), "not JSON"))

        kept.compare("fingerprints/delivery-too-many-refused", answer)
    }

    @Test
    fun `nothing is saved of a strict delivery with a refused line`() {
        val answer = deliverer.deliver("${Fingerprints.DELIVERY}&strict=true", listOf(line(13, 1), "not JSON"))

        kept.compare("fingerprints/delivery-strict", answer)
    }

    @Test
    fun `nothing is saved when more would be removed than is allowed`() {
        deliverer.deliver(Fingerprints.DELIVERY, listOf(line(14, 1))).expect(200)
        val lines = listOf(Fingerprints.removed("en/print-14"))

        val answer = deliverer.deliver("${Fingerprints.DELIVERY}&allowRemovals=0", lines)

        kept.compare("fingerprints/delivery-too-many-removals", answer)
    }

    @Test
    fun `gzip that isn't gzip`() {
        val body = "not packed".toByteArray()

        val answer = RawDelivery.send(deliverer, Fingerprints.DELIVERY, body, encoding = "gzip")

        kept.compare("fingerprints/delivery-broken-gzip", answer)
    }

    @Test
    fun `more than 500,000 lines`() {
        val lines = RawDelivery.gzip(ByteArray(500_001) { '\n'.code.toByte() })

        val answer = RawDelivery.send(deliverer, Fingerprints.DELIVERY, lines, encoding = "gzip")

        kept.compare("fingerprints/delivery-too-many-lines", answer)
    }

    @Test
    fun `a method that the server doesn't know`() {
        val answer = deliverer.deliver("/ingest/fingerprints?method=vision9-crop9", listOf(line(15, 1)))

        kept.compare("fingerprints/delivery-unknown-method", answer)
    }

    private companion object {

        const val CARDS = 160
    }
}
