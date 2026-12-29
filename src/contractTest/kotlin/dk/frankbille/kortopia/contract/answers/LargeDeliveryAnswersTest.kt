package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/**
 * Far more cards and prices than there are today, on a server with the memory it has in the image: 256 MB, as every
 * server in these tests has. See [dk.frankbille.kortopia.contract.server.ServerProcess].
 */
class LargeDeliveryAnswersTest {

    private val server = TestServer()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `25,000 large cards and 60,000 prices are taken in and given out again`() {
        val deliverer = server.newDeliverer()
        deliverer.deliver("/ingest/sets", listOf(mapOf("id" to "en/big1", "name" to "Big Hollow"))).expect(200)
        val process = server.process

        deliver(deliverer, "/ingest/cards", (1..CARDS).asSequence().map(::card))
        deliver(deliverer, MossHollow.pricesAddress(MossHollow.FIRST_DAY), prices(market = 100))
        deliver(deliverer, MossHollow.pricesAddress(MossHollow.SECOND_DAY), prices(market = 120))

        val listed = deliverer.get("/ingest/cards").expect(200)
        assertThat(listed.body.count { it == '\n'.code.toByte() }).isEqualTo(CARDS)
        val changes = server.administrator().get("/changes/cards?limit=10000").expect(200)
        // The set is one of the 10,000.
        assertThat(changes.json.get("sets")).hasSize(1)
        assertThat(changes.json.get("cards")).hasSize(9_999)
        assertThat(server.process).isSameAs(process)
        assertThat(process.isRunning).isTrue()
    }

    private fun card(number: Int): String =
        """{"id":"en/big1-$number","set":"en/big1","name":"Pebblit $number","number":"$number",""" +
            """"versions":["normal","reverse"],"extra":{"story":"$STORY"}}"""

    /** One for each card, and a second one for some of them. */
    private fun prices(market: Int): Sequence<String> =
        (1..PRICES_EACH_DAY).asSequence().map { number ->
            val card = (number - 1) % CARDS + 1
            val version = if (number > CARDS) "reverse" else "normal"
            """{"card":"en/big1-$card","version":"$version","market":$market}"""
        }

    /** Packed while it is made, so the test never holds all of it. */
    private fun deliver(
        deliverer: Client,
        path: String,
        lines: Sequence<String>,
    ) {
        val packed = ByteArrayOutputStream()
        GZIPOutputStream(packed).use { output ->
            lines.forEach { output.write((it + "\n").toByteArray()) }
        }

        val answer = RawDelivery.send(deliverer, path, packed.toByteArray(), encoding = "gzip").expect(200)

        assertThat(answer.json.get("refusedCount").asInt()).describedAs(answer.text).isZero()
    }

    private companion object {

        const val CARDS = 25_000
        const val PRICES_EACH_DAY = 30_000

        /** About 3 KB. */
        val STORY = "Moss grows. ".repeat(250)
    }
}
