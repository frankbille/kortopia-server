package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.altered
import dk.frankbille.kortopia.server.portfolio.at
import dk.frankbille.kortopia.server.portfolio.change
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.daily
import dk.frankbille.kortopia.server.portfolio.does
import dk.frankbille.kortopia.server.portfolio.first
import dk.frankbille.kortopia.server.portfolio.gone
import dk.frankbille.kortopia.server.portfolio.have
import dk.frankbille.kortopia.server.portfolio.june
import dk.frankbille.kortopia.server.portfolio.name
import dk.frankbille.kortopia.server.portfolio.news
import dk.frankbille.kortopia.server.portfolio.toDay
import dk.frankbille.kortopia.server.portfolio.withCards
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.Base64

/** The cursor of `GET /portfolio/values`, and who sees whose days. */
class PortfolioValueControllerTest {

    private val server = Server.shared

    private lateinit var sync: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.withCards()
    }

    private fun phone(
        user: String = "anna",
        device: String = "one",
    ) = Phone(server.signedIn(user, device))

    private fun news(
        phone: Phone,
        cursor: String? = null,
        limit: Int? = null,
    ) = server.news(phone.client, cursor, limit)

    private fun status(
        client: Client,
        query: String = "",
    ) = client.get("/portfolio/values?$query").status

    @Nested
    inner class Pages {

        @Test
        fun `pages give every day once, and nothing new is an empty list that can be asked again`() {
            sync.daily(10, 11, 12, 13, 14)
            sync.prices(june(12), price("en/moss-1", 5), currency = "USD")
            val anna = phone()
            anna.does(have(at(10)))

            val paged = news(anna, limit = 1)

            assertThat(paged.days.map { it.name() }).doesNotHaveDuplicates().hasSize(6)
            assertThat(paged.byName).isEqualTo(news(anna).byName)
            repeat(2) {
                val again = news(anna, paged.cursor, limit = 1)
                assertThat(again.days).isEmpty()
                assertThat(again.cursor).isEqualTo(paged.cursor)
            }
        }

        @Test
        fun `a cursor from before anything was there gets all that comes later`() {
            val anna = phone()
            val empty = news(anna)
            sync.daily(12, 13)
            anna.does(have(at(12)))

            assertThat(news(anna, empty.cursor).june.keys).containsExactlyInAnyOrder(12, 13)
        }

        @Test
        fun `days that change between two pages are not lost`() {
            sync.daily(10, 11, 12, 13)
            val anna = phone()
            anna.does(have(at(10)))
            server.settled()
            val page = anna.client.get("/portfolio/values?limit=2")
            assertThat(page["more"].asBoolean()).isTrue()

            sync.daily(10, market = 70)

            val seen =
                page["days"].associate { it.name() to it.toDay() } +
                    news(anna, page["cursor"].asString(), limit = 2).byName
            assertThat(seen).isEqualTo(news(anna).byName)
        }

        @Test
        fun `refuses a cursor that has expired or is broken, and a limit out of range`() {
            sync.daily(12, 13)
            val anna = phone()
            anna.does(have(at(12)))
            val cursor = news(anna).cursor

            val parts = String(Base64.getUrlDecoder().decode(cursor)).split('.', limit = 4)
            val wrongKey =
                Base64.getUrlEncoder().withoutPadding().encodeToString(
                    "${parts.take(3).joinToString(".")}.x.y".toByteArray(),
                )
            for (query in listOf(
                "cursor=nonsense",
                "cursor=%21%21",
                "cursor=$wrongKey",
                "limit=0",
                "limit=10001",
                "limit=-1",
            )) {
                assertThat(status(anna.client, query)).describedAs(query).isEqualTo(400)
            }
            assertThat(status(anna.client, "limit=10000")).isEqualTo(200)

            assertThat(server.admin().post("/admin/expire-cursors").status).isEqualTo(204)

            assertThat(status(anna.client, "cursor=$cursor")).isEqualTo(410)
            assertThat(news(anna).june.keys).containsExactlyInAnyOrder(12, 13)
        }

        @Test
        fun `a price of a card that only somebody else has doesn't move the cursor`() {
            sync.prices(june(13), price("en/moss-1", 100), price("en/moss-2", 10))
            val anna = phone("anna")
            anna.does(have(at(13)))
            phone("bert").does(have(at(13), card = 2))
            val cursor = news(anna).cursor

            sync.prices(june(13), price("en/moss-1", 100), price("en/moss-2", 20))

            val news = news(anna, cursor)
            assertThat(news.days).isEmpty()
            assertThat(news.cursor).isEqualTo(cursor)
        }
    }

    @Nested
    inner class Access {

        @Test
        fun `nobody gets the days of another, also with the same copy id or the other's cursor`() {
            sync.daily(12, 13)
            val anna = phone("anna")
            val bert = phone("bert")
            val admin = Phone(server.admin())
            val add = have(at(12))
            anna.does(add)
            val annas = news(anna)

            for (other in listOf(bert, admin)) {
                assertThat(news(other).days).isEmpty()
                assertThat(status(other.client, "cursor=${annas.cursor}")).isEqualTo(410)
            }

            // The same id is a copy of their own.
            bert.does(have(at(12), copy = add.copyId, version = "reverse"), have(at(12), card = 2))
            sync.prices(june(13), price("en/moss-2", 5))
            assertThat(news(anna, annas.cursor).days).isEmpty()
            bert.does(gone(add.copyId, at(13)))
            assertThat(news(anna, annas.cursor).days).isEmpty()
            assertThat(news(anna).byName).isEqualTo(annas.byName)

            admin.does(have(at(13), copy = add.copyId))
            assertThat(news(admin).june).containsExactlyEntriesOf(mapOf(13 to first(100)))
            assertThat(news(anna).byName).isEqualTo(annas.byName)
        }

        @Test
        fun `only a signed in user gets days`() {
            assertThat(status(server.anonymous())).isEqualTo(401)
            assertThat(status(sync)).isEqualTo(403)
        }

        private fun rows() =
            listOf("portfolio_value", "portfolio_copy_past", "portfolio_value_work").map {
                server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $it", Int::class.java)
            }

        @Test
        fun `deleting a user removes every row about their days`() {
            sync.daily(12, 13)
            val anna = phone("anna")
            val bert = phone("bert")
            for (one in listOf(anna, bert)) {
                val add = have(at(12))
                one.does(add, altered(add.copyId, at(13), version = "reverse"))
            }
            server.settled()
            assertThat(rows()).containsExactly(4, 2, 2)

            assertThat(anna.client.post("/me/delete", emptyMap<String, Any>()).status).isEqualTo(204)

            assertThat(rows()).containsExactly(2, 1, 1)
            sync.daily(14)
            assertThat(news(bert).june.keys).containsExactlyInAnyOrder(12, 13, 14)
        }
    }
}
