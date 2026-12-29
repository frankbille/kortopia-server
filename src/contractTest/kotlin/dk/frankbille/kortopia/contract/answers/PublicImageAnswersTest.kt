package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** Pictures when the owner lets everybody see the catalogue. */
class PublicImageAnswersTest {

    private val server = TestServer(settings = mapOf("KORTOPIA_PUBLIC_CATALOG" to "true"))
    private val kept = KeptAnswers()
    private val large = Drawings.png(120)

    @BeforeAll
    fun fill() {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        deliverer.deliverPictures(listOf("large:en/moss1-001" to large)).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `a picture with its version may be kept by anybody`() {
        val version = Drawings.sha256(large).take(16)

        kept.compare("images/public-with-version", server.anonymous().get("/images/en/moss1-001/large?v=$version"))
    }

    @Test
    fun `a picture without a version may be kept by anybody, and is checked each time`() {
        kept.compare("images/public-without-version", server.anonymous().get("/images/en/moss1-001/large"))
    }
}
