package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** Pictures, as the program that delivers sends them. */
class ImageAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `pictures of all three kinds are saved`() {
        val delivery = deliverer.deliverPictures(
            listOf(
                "large:en/moss1-001" to Drawings.png(120),
                "small:en/moss1-001" to Drawings.jpeg(120),
                "large:en/moss1-002" to Drawings.webp,
            ),
        )

        kept.compare("images/delivery-saved", delivery)
    }
}
