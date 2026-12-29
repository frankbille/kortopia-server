package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** The pictures that the program that delivers is told the server has. */
class ListedImageAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        deliverer.deliverPictures(
            listOf(
                "large:en/moss1-002" to Drawings.webp,
                "large:en/moss1-001" to Drawings.png(120),
                "small:en/moss1-001" to Drawings.png(60, width = 100, height = 140),
                "large:ja/koke1-001" to Drawings.png(30),
                "small:ja/koke1-001" to Drawings.png(31),
            ),
        ).expect(200)
        deliverer.deliver("/ingest/cards", listOf(mapOf("id" to "ja/koke1-001", "removed" to true))).expect(200)
        nameTheMadePicture()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    /** It is a JPEG, and those can differ between versions of Java. */
    private fun nameTheMadePicture() {
        val made = server.administrator().get("/images/en/moss1-002/small").expect(200)
        kept.call(Drawings.sha256(made.body), "checksum of the small picture made of Fernling")
    }

    @Test
    fun `every picture has a line, also those of removed cards`() {
        kept.compare("delivery/listed-pictures", deliverer.get("/ingest/images"))
    }
}
