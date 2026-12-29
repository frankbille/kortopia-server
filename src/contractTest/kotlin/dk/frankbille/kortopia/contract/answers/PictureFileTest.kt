package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** Where the pictures are in the data folder. The folder outlives the server that wrote it. */
class PictureFileTest {

    private val server = TestServer()
    private val picture = Drawings.png(60, 100, 140)
    private val delivery = listOf("small:en/moss1-001" to picture)
    private lateinit var deliverer: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        deliverer.deliverPictures(delivery).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `a file is called what its checksum is, in a folder with the beginning of it`() {
        assertThat(Files.readAllBytes(file())).isEqualTo(picture)
    }

    /** As after the database is restored and the folder isn't. */
    @Test
    fun `a picture whose file is lost isn't listed, and is saved when it comes again`() {
        val phone = server.administrator()
        Files.delete(file())

        phone.get("/images/en/moss1-001/small").expect(404)
        assertThat(deliverer.get("/ingest/images").expect(200).text).isEmpty()

        deliverer.deliverPictures(delivery).expect(200)

        assertThat(phone.get("/images/en/moss1-001/small").expect(200).body).isEqualTo(picture)
        assertThat(Files.readAllBytes(file())).isEqualTo(picture)
    }

    private fun file(): Path {
        val checksum = Drawings.sha256(picture)
        return server.dataFolder.resolve("images").resolve(checksum.take(2)).resolve(checksum)
    }
}
