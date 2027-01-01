package dk.frankbille.kortopia.server.price.graded.delivery

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.gradedPrice
import dk.frankbille.kortopia.server.fixture.gradedPrices
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.refusals
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.queryForObject
import tools.jackson.databind.JsonNode

private const val ADDRESS = "/ingest/graded-prices?source=slabsales&currency=USD&day=2030-06-15"

/** Today is 2030-06-15. */
class GradedPriceDeliveryTest {

    private val server = Server.shared

    private lateinit var sync: Client

    private lateinit var user: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        user = server.signedIn("reader")
        sync.sets(set("en/moss"))
        sync.cards(card("en/moss-1"), card("en/moss-2"))
        Phone(user).sync(add(card = pebblitOf("en/moss-1")), add(card = pebblitOf("en/moss-2")))
    }

    private fun pebblitOf(id: String) =
        mapOf(
            "id" to id,
            "name" to "Pebblit",
            "number" to id.substringAfter('-'),
            "setID" to "moss",
            "setName" to "Moss Hollow",
            "versions" to listOf("normal"),
        )

    private fun ask(cursor: String? = null) =
        user.get("/portfolio/graded-prices${cursor?.let { "?cursor=$it" }.orEmpty()}").also {
            assertThat(it.status).describedAs(it.text).isEqualTo(200)
        }

    private fun JsonNode.read() =
        values().map { listOf(it["card"].asString(), it["day"].asString(), it["market"]?.asLong()) }

    private fun points(): Long = server.jdbcTemplate.queryForObject<Long>("SELECT COUNT(*) FROM graded_price_point")!!

    @Test
    fun `the same day twice changes nothing, and the phone hears nothing`() {
        val lines = arrayOf(gradedPrice("en/moss-1", 100, low = 50), gradedPrice("en/moss-2", null))
        assertThat(sync.gradedPrices("2030-06-14", *lines).counts()).containsExactly(2, 0, 0, 0)
        val first = ask()
        assertThat(first["prices"].read())
            .containsExactly(listOf("en/moss-1", "2030-06-14", 100L), listOf("en/moss-2", "2030-06-14", null))
        val cursor = first["cursor"].asString()

        assertThat(sync.gradedPrices("2030-06-14", *lines).counts()).containsExactly(0, 0, 2, 0)

        assertThat(ask(cursor)["prices"].size()).isZero()
        assertThat(ask(cursor)["cursor"].asString()).isEqualTo(cursor)
        assertThat(points()).isEqualTo(2)
    }

    @Test
    fun `a corrected day and a price that is taken away are heard of`() {
        sync.gradedPrices("2030-06-15", gradedPrice("en/moss-1", 100))
        var cursor = ask()["cursor"].asString()

        assertThat(sync.gradedPrices("2030-06-15", gradedPrice("en/moss-1", 90)).counts()).containsExactly(0, 1, 0, 0)
        assertThat(ask(cursor)["prices"].read()).containsExactly(listOf("en/moss-1", "2030-06-15", 90L))
        cursor = ask(cursor)["cursor"].asString()

        assertThat(sync.gradedPrices("2030-06-15", gradedPrice("en/moss-1", null)).counts()).containsExactly(0, 1, 0, 0)
        val gone = ask(cursor)["prices"].single()
        assertThat(gone.has("market")).isFalse()
        assertThat(gone.has("low")).isFalse()
    }

    @Test
    fun `a newer day with the same amounts is heard of, and an older day isn't`() {
        sync.gradedPrices("2030-06-13", gradedPrice("en/moss-1", 100))
        var cursor = ask()["cursor"].asString()

        assertThat(sync.gradedPrices("2030-06-15", gradedPrice("en/moss-1", 100)).counts()).containsExactly(1, 0, 0, 0)
        assertThat(ask(cursor)["prices"].read()).containsExactly(listOf("en/moss-1", "2030-06-15", 100L))
        cursor = ask(cursor)["cursor"].asString()

        assertThat(sync.gradedPrices("2030-06-14", gradedPrice("en/moss-1", 80)).counts()).containsExactly(1, 0, 0, 0)
        assertThat(ask(cursor)["prices"].size()).isZero()
        assertThat(ask()["prices"].read()).containsExactly(listOf("en/moss-1", "2030-06-15", 100L))
        assertThat(points()).isEqualTo(3)
    }

    @Test
    fun `companies, grades, versions, sources and currencies are never mixed`() {
        val lines =
            arrayOf(
                gradedPrice("en/moss-1", 1),
                gradedPrice("en/moss-1", 2, grade = "10"),
                gradedPrice("en/moss-1", 3, company = "cgc"),
                gradedPrice("en/moss-1", 4, version = "reverse"),
            )
        assertThat(sync.gradedPrices("2030-06-15", *lines).counts()).containsExactly(4, 0, 0, 0)
        sync.gradedPrices("2030-06-15", gradedPrice("en/moss-1", 5), currency = "EUR")
        sync.gradedPrices("2030-06-15", gradedPrice("en/moss-1", 6), source = "slabshop")

        assertThat(ask()["prices"].values().map { it["market"].asLong() }).containsExactly(1L, 2L, 3L, 4L, 5L, 6L)
    }

    @Test
    fun `refuses companies and grades that aren't known, and unknown cards, line by line`() {
        val good = (1..70).map { gradedPrice("en/moss-1", 1, version = "v$it") }
        val wrong: List<Any> =
            listOf(
                gradedPrice("en/moss-2", 1, company = "nobody"),
                gradedPrice("en/moss-2", 1, grade = "11"),
                gradedPrice("en/moss-2", 1, company = "psa", grade = "9.5"),
                price("en/moss-2", 1) + ("company" to "psa"),
                price("en/moss-2", 1) + ("grade" to "9"),
                gradedPrice("en/none-1", 1),
                gradedPrice("en/moss-1", 2, version = "v1"),
            )

        val answer = sync.deliver(ADDRESS, good + wrong)

        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        assertThat(answer.counts()).containsExactly(70, 0, 0, 0)
        assertThat(answer.refusals().map { it.second })
            .containsExactly("invalid", "invalid", "invalid", "invalid", "invalid", "unknown_card", "duplicate")
    }

    @Test
    fun `saves nothing when more than a tenth is refused`() {
        val answer =
            sync.deliver(ADDRESS, listOf(gradedPrice("en/moss-1", 1), gradedPrice("en/moss-2", 1, grade = "11")))

        assertThat(answer.status).describedAs(answer.text).isEqualTo(422)
        assertThat(ask()["prices"].size()).isZero()
        assertThat(points()).isZero()
    }

    @Test
    fun `the ordinary prices are byte for byte as before, cursor included`() {
        sync.prices("2030-06-14", price("en/moss-1", 10), price("en/moss-2", 20))
        val cursor = user.get("/changes/prices")["cursor"].asString()
        sync.prices("2030-06-14", price("en/moss-1", 11))

        fun readAll() =
            listOf(
                user.get("/changes/prices"),
                user.get("/changes/prices?cursor=$cursor"),
                user.post("/prices/lookup", mapOf("ids" to listOf("en/moss-1", "en/moss-2"))),
                user.get("/cards/en/moss-1/prices"),
                user.get("/cards/en/moss-1/prices/history"),
                user.get("/sets/en/moss/prices"),
            ).map { it.text }
        val before = readAll()

        sync.gradedPrices("2030-06-15", gradedPrice("en/moss-1", 999), gradedPrice("en/moss-2", null))

        assertThat(readAll()).isEqualTo(before)
    }

    @Test
    fun `only a key for delivering may deliver`() {
        val lines = listOf(gradedPrice("en/moss-1", 1))

        assertThat(server.anonymous().deliver(ADDRESS, lines).status).isEqualTo(401)
        assertThat(user.deliver(ADDRESS, lines).status).isEqualTo(403)
        assertThat(server.admin().deliver(ADDRESS, lines).status).isEqualTo(403)
        assertThat(points()).isZero()
    }
}
