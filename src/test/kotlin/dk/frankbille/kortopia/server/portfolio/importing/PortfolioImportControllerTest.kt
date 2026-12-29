package dk.frankbille.kortopia.server.portfolio.importing

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.portfolio.Local
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.at
import dk.frankbille.kortopia.server.portfolio.entry
import dk.frankbille.kortopia.server.portfolio.first
import dk.frankbille.kortopia.server.portfolio.gone
import dk.frankbille.kortopia.server.portfolio.have
import dk.frankbille.kortopia.server.portfolio.newId
import dk.frankbille.kortopia.server.portfolio.pebblit
import dk.frankbille.kortopia.server.portfolio.remove
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What `POST /portfolio/import` makes of a portfolio from before there was a server. */
class PortfolioImportControllerTest {

    private val server = Server.shared

    @BeforeEach
    fun reset() = server.reset()

    private fun phone(
        device: String = "one",
        user: String = "anna",
    ) = Phone(server.signedIn(user, device))

    private fun Phone.import(vararg entries: Map<String, Any>): Pair<Int, Int> {
        val answer = client.post("/portfolio/import", mapOf("entries" to entries.toList()))
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        return answer["added"].asInt() to answer["known"].asInt()
    }

    @Nested
    inner class Copies {

        @Test
        fun `entries become copies, and the same ones imported again add nothing`() {
            val one = phone()
            val entries = arrayOf(entry(quantity = 3), entry(version = "reverse", card = pebblit(2)))
            assertThat(one.import(*entries)).isEqualTo(4 to 0)
            one.sync()
            val cursor = one.cursor
            assertThat(one.copies.values).containsExactlyInAnyOrder(
                Local("en/moss-1", "normal", ""),
                Local("en/moss-1", "normal", ""),
                Local("en/moss-1", "normal", ""),
                Local("en/moss-2", "reverse", ""),
            )
            assertThat(one.import(*entries)).isEqualTo(0 to 4)
            assertThat(one.send()["cursor"].asString()).describedAs("nothing new").isEqualTo(cursor)
        }

        @Test
        fun `the ids of the copies come from the entry's id alone`() {
            val one = phone()
            val id = "0b6f2f0e-7d1c-4a57-9a7c-2f3d9d8e1a11"
            one.import(entry(id.uppercase(), quantity = 2))
            // If this changes, a portfolio that is imported again after an update is doubled.
            assertThat(
                one.fresh().keys,
            ).containsExactlyInAnyOrder("ca05d93e-9226-5033-ac4f-c8eb4758056e", "42fc4538-c6b9-5b8a-b240-a81768349555")
            assertThat(one.import(entry(id, quantity = 2))).isEqualTo(0 to 2)
        }

        @Test
        fun `two phones with different entries get the sum`() {
            val one = phone("one")
            val two = phone("two")
            assertThat(one.import(entry(quantity = 2))).isEqualTo(2 to 0)
            assertThat(two.import(entry(quantity = 3))).isEqualTo(3 to 0)
            assertThat(one.fresh()).hasSize(5)
        }

        @Test
        fun `a higher quantity adds only the new ones, and a removed copy stays removed`() {
            val one = phone()
            val id = newId()
            one.import(entry(id, quantity = 2))
            one.sync()
            val gone = one.copies.keys.first()
            one.sync(remove(gone))
            assertThat(one.import(entry(id, quantity = 2))).isEqualTo(0 to 2)
            assertThat(one.import(entry(id, quantity = 4))).isEqualTo(2 to 2)
            assertThat(one.fresh()).hasSize(3).doesNotContainKey(gone)
        }

        @Test
        fun `an entry that is in one request twice is made once`() {
            val one = phone()
            val id = newId()
            assertThat(one.import(entry(id, quantity = 2), entry(id, quantity = 3))).isEqualTo(3 to 2)
            assertThat(one.fresh()).hasSize(3)
        }

        @Test
        fun `the same import id of two users makes two sets of copies`() {
            val body = mapOf("entries" to listOf(entry(quantity = 2)))
            val a = phone(user = "anna")
            val b = phone(user = "bert")
            assertThat(a.client.post("/portfolio/import", body)["added"].asInt()).isEqualTo(2)
            assertThat(b.client.post("/portfolio/import", body)["added"].asInt()).isEqualTo(2)
            assertThat(a.fresh()).hasSize(2)
            assertThat(b.fresh()).hasSize(2)
        }
    }

    @Nested
    inner class Limits {

        @Test
        fun `an entry can have a thousand copies`() {
            val one = phone()
            assertThat(one.import(entry(quantity = 1000))).isEqualTo(1000 to 0)
            assertThat(one.fresh()).hasSize(1000)
        }

        @Test
        fun `one bad entry means that nothing is saved, and says which`() {
            val one = phone()
            for (bad in listOf<Map<String, Any?>>(
                entry() + ("quantity" to 0),
                entry() + ("quantity" to 1001),
                entry() + ("id" to "x"),
                entry() - "card",
                entry() - "version",
                entry() + ("addedAt" to -1),
                entry(card = pebblit() - "setName"),
            )) {
                val answer =
                    one.client.post(
                        "/portfolio/import",
                        mapOf("entries" to listOf(entry(), bad)),
                        wrong = true,
                    )
                assertThat(answer.status).describedAs("$bad").isEqualTo(400)
                assertThat(answer["code"].asString()).isEqualTo("invalid")
                assertThat(answer["detail"].asString()).startsWith("Entry 2: ")
            }
            assertThat(one.fresh()).isEmpty()
        }

        @Test
        fun `one import has at most 50000 copies`() {
            val one = phone()
            val answer = one.client.post("/portfolio/import", mapOf("entries" to List(51) { entry(quantity = 1000) }))
            assertThat(answer.status).isEqualTo(400)
            assertThat(one.fresh()).isEmpty()
        }
    }
}
