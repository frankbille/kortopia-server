package dk.frankbille.kortopia.server.card.index

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class CardIndexServiceTest {

    private val server = Server.shared
    private val index get() = server.bean<CardIndexService>()
    private lateinit var sync: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        sync.sets(set("en/moss1"))
    }

    private fun readRows() =
        server.jdbcTemplate.query("SELECT card_id, names, keys, number FROM card_index ORDER BY card_id") { row, _ ->
            (1..4).map { row.getString(it) }
        }

    @Test
    fun `rows that are gone or wrong are made again, without telling the phones`() {
        sync.cards(card("en/moss1-001"), card("en/moss1-002"), card("en/moss1-003"))
        val right = readRows()

        assertThat(right).hasSize(3)

        val phone = server.signedIn("reader")
        val cursor = phone.get("/changes/cards")["cursor"].asString()
        val head = server.bean<FeedService>().findLastRevision(FeedName.CARDS)

        server.jdbcTemplate.update("DELETE FROM card_index WHERE card_id = ?", "en/moss1-001")
        server.jdbcTemplate.update("UPDATE card_index SET names = 'wrong' WHERE card_id = ?", "en/moss1-002")
        server.jdbcTemplate.update("UPDATE card_index SET number = NULL WHERE card_id = ?", "en/moss1-003")

        assertThat(index.check()).isEqualTo(3)
        assertThat(readRows()).isEqualTo(right)
        assertThat(index.check()).isZero()
        assertThat(server.bean<FeedService>().findLastRevision(FeedName.CARDS)).isEqualTo(head)

        val changes = phone.get("/changes/cards?cursor=$cursor")
        for (field in listOf("sets", "cards", "removedSets", "removedCards")) assertThat(changes[field].size()).isZero()
    }

    @Test
    fun `a delivery with nothing new writes nothing`() {
        sync.cards(card("en/moss1-001"))
        server.jdbcTemplate.update("UPDATE card_index SET names = 'left alone'")
        assertThat(sync.cards(card("en/moss1-001")).counts()).containsExactly(0, 0, 1, 0)
        assertThat(readRows().single()[1]).isEqualTo("left alone")
        assertThat(index.check()).isEqualTo(1)
    }

    @Test
    fun `names with control characters can be delivered`() {
        sync.cards(
            card(
                "en/moss1-001",
                more =
                    arrayOf(
                        "name" to "Peb\u0000blit",
                        "number" to "0\u00001",
                        "names" to mapOf("fr" to "Cail\u0001lou"),
                    ),
            ),
        )
        assertThat(readRows().single()[1]).contains("peb blit", "cail lou")
        assertThat(index.check()).isZero()
    }

    @Test
    fun `the index made again follows a correction, not what was delivered`() {
        sync.cards(card("en/moss1-001", more = arrayOf("name" to "Pebblit", "number" to "001")))
        // A correction, as the backoffice writes it: the delivered body stays, the correction is beside it.
        server.jdbcTemplate.update(
            "INSERT INTO card_correction (card_id, fields, rev, updated_at) VALUES (?, ?, ?, ?)",
            "en/moss1-001",
            """{"name":{"value":"Pebblit II","who":"mira","at":1}}""",
            1L,
            1L,
        )
        server.jdbcTemplate.update("DELETE FROM card_index WHERE card_id = ?", "en/moss1-001")

        assertThat(index.check()).isEqualTo(1)

        val names =
            server.jdbcTemplate.queryForObject(
                "SELECT names FROM card_index WHERE card_id = 'en/moss1-001'",
                String::class.java,
            )
        assertThat(names).contains("pebblit ii")
        // And a delivery writes the index from the body with the correction applied.
        sync.cards(card("en/moss1-001", more = arrayOf("name" to "Pebblit", "number" to "001", "rarity" to "Rare")))
        assertThat(readRows().single()[1]).contains("pebblit ii")
    }
}
