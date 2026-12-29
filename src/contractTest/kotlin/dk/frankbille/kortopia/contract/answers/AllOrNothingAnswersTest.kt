package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/** What is sent together is saved together, or not at all. */
class AllOrNothingAnswersTest {

    private val server = TestServer()
    private lateinit var deliverer: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Deliveries {

        @Test
        fun `nothing is saved when too many lines after many good ones are refused`() {
            val lines = (1..2500).map { line("en/bad$it") } + List(300) { "not JSON" }

            val answer = deliverer.deliver("/ingest/sets", lines).expect(422)

            assertThat(answer.text("code")).isEqualTo("too_many_refused")
            assertThat(savedSets("bad")).isZero()
        }

        @Test
        fun `nothing is saved of a gzip delivery that is cut off after many lines`() {
            val packed = ByteArrayOutputStream()
            val output = GZIPOutputStream(packed, true)
            (1..2000).forEach { output.write((line("en/cut$it") + "\n").toByteArray()) }
            // All of these lines can be unpacked from this, but the end of the file is missing.
            output.flush()

            val answer = RawDelivery.send(deliverer, "/ingest/sets", packed.toByteArray(), encoding = "gzip")

            assertThat(answer.expect(400).text("code")).isEqualTo("invalid")
            assertThat(savedSets("cut")).isZero()
        }

        @Test
        fun `an id is refused the second time, also far from the first`() {
            val lines = (1..1499).map { line("en/twice$it") } + line("en/twice1")

            val answer = deliverer.deliver("/ingest/sets", lines).expect(200)

            assertThat(answer.json.get("added").asInt()).isEqualTo(1499)
            val refused = answer.json.get("refused").single()
            assertThat(refused.get("line").asInt()).isEqualTo(1500)
            assertThat(refused.get("code").asString()).isEqualTo("duplicate")
        }

        private fun line(id: String): String =
            """{"id":"$id","name":"Lichen"}"""

        private fun savedSets(name: String): Long =
            server.database.value("SELECT COUNT(*) FROM card_set WHERE id LIKE ?", "en/$name%") as Long
    }

    @Nested
    inner class Changes {

        @Test
        fun `no copy is saved when the changes can't be noted`() {
            val phone = server.newUser("sigrid")
            server.database.update("ALTER TABLE portfolio_change RENAME TO portfolio_change_away")
            try {
                syncTwo(phone)
            } finally {
                server.database.update("ALTER TABLE portfolio_change_away RENAME TO portfolio_change")
            }

            assertThat(copiesOf(phone)).isZero()
        }

        /** The table can still be read, so the server only fails when it writes. */
        @Test
        fun `no copy is saved when writing the changes down fails at the end`() {
            val phone = server.newUser("thyra")
            server.database.update("ALTER TABLE portfolio_change ADD CONSTRAINT none CHECK (FALSE) NOT VALID")
            try {
                syncTwo(phone)
            } finally {
                server.database.update("ALTER TABLE portfolio_change DROP CONSTRAINT none")
            }

            assertThat(copiesOf(phone)).isZero()
        }

        private fun syncTwo(phone: Client) {
            PhoneChanges.sync(
                phone,
                PhoneChanges.add(change = 1, copy = 1),
                PhoneChanges.add(change = 2, copy = 2),
            ).expect(500)
        }

        private fun copiesOf(phone: Client): Long =
            server.database.value(
                "SELECT COUNT(*) FROM portfolio_copy WHERE user_id = ?",
                phone.get("/me").text("id"),
            ) as Long
    }
}
