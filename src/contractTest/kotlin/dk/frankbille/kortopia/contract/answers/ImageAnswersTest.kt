package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import javax.imageio.ImageIO

/** Pictures, as the app gets them. The tests only read. */
class ImageAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    private val large = Drawings.png(120)
    private val ownSmall = Drawings.png(60, width = 100, height = 140)
    private val jpeg = Drawings.jpeg(120)
    private val narrow = Drawings.png(30, width = 100, height = 140)

    @BeforeAll
    fun fill() {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        val reed = mapOf("id" to "en/fern1-001", "set" to "en/fern1", "name" to "Reedling", "number" to "1")
        deliverer.deliver("/ingest/cards", listOf(reed)).expect(200)
        deliverer.deliverPictures(
            listOf(
                "large:en/moss1-001" to large,
                "small:en/moss1-001" to ownSmall,
                "large:en/moss1-002" to Drawings.webp,
                "large:en/fern1-001" to jpeg,
                "large:ja/koke1-001" to narrow,
                "large:${MossHollow.oddOne["id"]}" to narrow,
            ),
        ).expect(200)
        deliverer.deliver("/ingest/cards", listOf(mapOf("id" to "ja/koke1-001", "removed" to true))).expect(200)
        phone = server.administrator()
        nameWhatDiffersBetweenMachines()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    /** JPEG files can differ between versions of Java: the one the tests draw, and those the server makes. */
    private fun nameWhatDiffersBetweenMachines() {
        name("the JPEG", phone.get("/images/en/fern1-001/large"))
        name("the small picture made of the JPEG", phone.get("/images/en/fern1-001/small"))
        name("the small picture made of Fernling", phone.get("/images/en/moss1-002/small"))
        name("the small picture made of the odd one", phone.get("/images/${MossHollow.ODD_ONE_IN_AN_ADDRESS}/small"))
    }

    private fun name(
        picture: String,
        answer: Answer,
    ) {
        val checksum = Drawings.sha256(answer.expect(200).body)
        kept.call(checksum, "checksum of $picture")
        kept.call(checksum.take(16), "version of $picture")
        kept.call("(${answer.body.size} bytes)", "the bytes of $picture")
    }

    private fun versionOf(content: ByteArray): String =
        Drawings.sha256(content).take(16)

    private fun assertIsDelivered(
        answer: Answer,
        content: ByteArray,
    ) {
        assertThat(answer.body).isEqualTo(content)
        assertThat(answer.header("ETag")).isEqualTo("\"${Drawings.sha256(content)}\"")
    }

    @Nested
    inner class AsDelivered {

        @Test
        fun `a PNG with its version can be kept for good`() {
            val answer = phone.get("/images/en/moss1-001/large?v=${versionOf(large)}")

            kept.compare("images/png-with-version", answer)
            assertIsDelivered(answer, large)
        }

        @Test
        fun `a PNG without a version has to be checked each time`() {
            val answer = phone.get("/images/en/moss1-001/large")

            kept.compare("images/png-without-version", answer)
        }

        @Test
        fun `a PNG with another version has to be checked each time`() {
            val answer = phone.get("/images/en/moss1-001/large?v=0000000000000000")

            kept.compare("images/png-with-wrong-version", answer)
        }

        @Test
        fun `a small picture of its own`() {
            val answer = phone.get("/images/en/moss1-001/small?v=${versionOf(ownSmall)}")

            kept.compare("images/own-small", answer)
            assertIsDelivered(answer, ownSmall)
        }

        @Test
        fun `a WebP`() {
            val answer = phone.get("/images/en/moss1-002/large?v=${versionOf(Drawings.webp)}")

            kept.compare("images/webp", answer)
            assertIsDelivered(answer, Drawings.webp)
        }

        @Test
        fun `a JPEG`() {
            val answer = phone.get("/images/en/fern1-001/large?v=${versionOf(jpeg)}")

            kept.compare("images/jpeg", answer)
            assertIsDelivered(answer, jpeg)
        }

        @Test
        fun `a picture the caller has isn't sent again`() {
            val etag = "\"${Drawings.sha256(large)}\""

            val answer = phone.get("/images/en/moss1-001/large?v=${versionOf(large)}", "If-None-Match" to etag)

            kept.compare("images/not-changed", answer)
        }
    }

    @Nested
    inner class TheSmallOneTheServerMakes {

        @Test
        fun `it is a JPEG`() {
            kept.compare("images/made-small", phone.get("/images/en/moss1-002/small"))
        }

        @Test
        fun `it is 240 wide, with the height to match`() {
            val picture = ImageIO.read(phone.get("/images/en/moss1-002/small").body.inputStream())

            assertThat(picture.width to picture.height).isEqualTo(240 to 336)
        }

        @Test
        fun `it isn't larger than a narrow original`() {
            val answer = phone.get("/images/${MossHollow.ODD_ONE_IN_AN_ADDRESS}/small")
            val picture = ImageIO.read(answer.body.inputStream())

            assertThat(picture.width to picture.height).isEqualTo(100 to 140)
            assertThat(answer.header("Content-Type")).isEqualTo("image/jpeg")
        }
    }

    @Nested
    inner class InTheCard {

        @Test
        fun `a card names its pictures by the start of their checksums`() {
            kept.compare("images/card-with-pictures", phone.get("/cards/en/moss1-001"))
        }

        @Test
        fun `the changes name them too`() {
            kept.compare("images/changes-with-pictures", phone.get("/changes/cards?language=en"))
        }
    }

    @Nested
    inner class NotFound {

        @Test
        fun `a card without a picture`() {
            kept.compare("images/no-picture", phone.get("/images/en/moss1-999/large"))
        }

        @Test
        fun `a size that there isn't`() {
            kept.compare("images/wrong-size", phone.get("/images/en/moss1-001/medium"))
        }

        @Test
        fun `a card that is removed`() {
            kept.compare("images/removed-card", phone.get("/images/ja/koke1-001/large"))
        }
    }
}
