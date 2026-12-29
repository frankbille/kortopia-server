package dk.frankbille.kortopia.server.price

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.refusals
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.queryForObject
import tools.jackson.databind.JsonNode

/** Today is 2030-06-15. */
class PriceTest {

    private val server = Server.shared

    private lateinit var sync: Client

    private lateinit var user: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        user = server.signedIn("reader")
        sync.sets(set("en/mh"), set("ja/mh"))
        sync.cards(card("en/mh-1"), card("en/mh-2"), card("ja/mh-1", "ja/mh"))
    }

    private fun findLatest(card: String = "en/mh-1") = user.get("/cards/$card/prices")["prices"].values().toList()

    private fun findHistory(
        query: String = "",
        card: String = "en/mh-1",
    ) = user.get("/cards/$card/prices/history$query")["series"].values().toList()

    private fun JsonNode.readPoints() =
        get("points").values().map { it.get("day").asString() to it.get("market")?.asLong() }

    private fun fetchChanges(
        cursor: String? = null,
        query: String = "",
    ): Answer =
        user.get("/changes/prices?x=1$query${cursor?.let { "&cursor=$it" }.orEmpty()}").also {
            assertThat(it.status).isEqualTo(200)
        }

    @Nested
    inner class Keeping {

        @Test
        fun `keeps the latest price and every day`() {
            assertThat(sync.prices("2030-06-13", price("en/mh-1", 100, low = 50)).counts()).containsExactly(1, 0, 0, 0)
            assertThat(sync.prices("2030-06-14", price("en/mh-1", 120, low = 50)).counts()).containsExactly(1, 0, 0, 0)

            val latest = findLatest().single()
            assertThat(latest.get("day").asString()).isEqualTo("2030-06-14")
            assertThat(latest.get("market").asLong()).isEqualTo(120)
            assertThat(latest.get("low").asLong()).isEqualTo(50)
            assertThat(findHistory().single().readPoints()).containsExactly("2030-06-13" to 100L, "2030-06-14" to 120L)
        }

        @Test
        fun `the same day twice changes nothing`() {
            val lines = arrayOf(price("en/mh-1", 100), price("en/mh-2", null))
            sync.prices("2030-06-15", *lines)
            val cursor = fetchChanges()["cursor"].asString()

            assertThat(sync.prices("2030-06-15", *lines).counts()).containsExactly(0, 0, 2, 0)

            assertThat(fetchChanges(cursor)["cursor"].asString()).isEqualTo(cursor)
        }

        @Test
        fun `a new day with the same amounts isn't told to the phones`() {
            sync.prices("2030-06-13", price("en/mh-1", 100))
            val cursor = fetchChanges()["cursor"].asString()

            assertThat(sync.prices("2030-06-14", price("en/mh-1", 100)).counts()).containsExactly(1, 0, 0, 0)

            assertThat(fetchChanges(cursor)["prices"].size()).isZero()
            assertThat(fetchChanges(cursor)["sources"][0]["day"].asString()).isEqualTo("2030-06-14")
            assertThat(findLatest().single().get("day").asString()).isEqualTo("2030-06-14")
        }

        @Test
        fun `a correction of today is told to the phones`() {
            sync.prices("2030-06-15", price("en/mh-1", 100))
            val cursor = fetchChanges()["cursor"].asString()

            assertThat(sync.prices("2030-06-15", price("en/mh-1", 90)).counts()).containsExactly(0, 1, 0, 0)

            assertThat(fetchChanges(cursor)["prices"][0]["market"].asLong()).isEqualTo(90)
            assertThat(findHistory().single().readPoints()).containsExactly("2030-06-15" to 90L)
        }

        @Test
        fun `an older day only changes the history, and leaves other days alone`() {
            sync.prices("2030-06-13", price("en/mh-1", 100))
            sync.prices("2030-06-15", price("en/mh-1", 150))
            val cursor = fetchChanges()["cursor"].asString()

            assertThat(sync.prices("2030-06-14", price("en/mh-1", 110)).counts()).containsExactly(1, 0, 0, 0)
            assertThat(sync.prices("2030-06-13", price("en/mh-1", 101)).counts()).containsExactly(0, 1, 0, 0)

            assertThat(fetchChanges(cursor)["prices"].size()).isZero()
            assertThat(fetchChanges(cursor)["sources"][0]["day"].asString()).isEqualTo("2030-06-15")
            assertThat(findLatest().single().get("market").asLong()).isEqualTo(150)
            assertThat(findHistory().single().readPoints()).containsExactly(
                "2030-06-13" to 101L,
                "2030-06-14" to 110L,
                "2030-06-15" to 150L,
            )
        }

        @Test
        fun `versions, sources and currencies are never mixed`() {
            sync.prices(
                "2030-06-15",
                price("en/mh-1", 100),
                price("en/mh-1", 300, version = "reverse"),
                price("en/mh-1", 5, version = ""),
            )
            sync.prices("2030-06-15", price("en/mh-1", 700), currency = "USD")
            sync.prices("2030-06-14", price("en/mh-1", 800), source = "tcgplayer", currency = "USD")

            val all =
                findLatest().map {
                    listOf(
                        it["version"].asString(),
                        it["source"].asString(),
                        it["currency"].asString(),
                        it["market"].asString(),
                    )
                }
            assertThat(all).containsExactly(
                listOf("", "cardmarket", "EUR", "5"),
                listOf("normal", "cardmarket", "EUR", "100"),
                listOf("normal", "cardmarket", "USD", "700"),
                listOf("normal", "tcgplayer", "USD", "800"),
                listOf("reverse", "cardmarket", "EUR", "300"),
            )
            assertThat(findHistory()).hasSize(5)
            assertThat(
                fetchChanges()["sources"].values().map {
                    it["source"].asString() + " " + it["currency"].asString() + " " +
                        it["day"].asString()
                },
            ).containsExactly("cardmarket EUR 2030-06-15", "cardmarket USD 2030-06-15", "tcgplayer USD 2030-06-14")
        }

        @Test
        fun `0 is an amount, and no amounts say that there is no price any more`() {
            sync.prices("2030-06-14", price("en/mh-1", 0, low = 0))
            assertThat(findLatest().single().get("market").asLong()).isZero()

            sync.prices("2030-06-15", price("en/mh-1", null))

            val latest = findLatest().single()
            assertThat(latest.has("market")).isFalse()
            assertThat(latest.has("low")).isFalse()
            assertThat(findHistory().single().readPoints()).containsExactly("2030-06-14" to 0L, "2030-06-15" to null)
        }
    }

    @Nested
    inner class Reading {

        @Test
        fun `cards without a price have none`() {
            assertThat(findLatest()).isEmpty()
            assertThat(findHistory()).isEmpty()
            assertThat(user.get("/sets/en/mh/prices")["prices"].size()).isZero()
            assertThat(fetchChanges()["sources"].size()).isZero()
        }

        @Test
        fun `gives the prices of a set and of many cards`() {
            sync.prices("2030-06-15", price("en/mh-1", 1), price("en/mh-2", 2), price("ja/mh-1", 3))

            fun readCards(answer: Answer) = answer["prices"].values().map { it["card"].asString() }
            assertThat(readCards(user.get("/sets/en/mh/prices"))).containsExactly("en/mh-1", "en/mh-2")
            assertThat(readCards(user.post("/prices/lookup", mapOf("ids" to listOf("ja/mh-1", "en/mh-2", "en/no-1")))))
                .containsExactly("en/mh-2", "ja/mh-1")

            sync.cards(removed("en/mh-2"))
            assertThat(readCards(user.get("/sets/en/mh/prices"))).containsExactly("en/mh-1")
            assertThat(user.get("/cards/en/mh-2/prices/history").status).isEqualTo(404)
        }

        @Test
        fun `history covers a year unless asked otherwise`() {
            for (day in listOf(
                "2029-06-14",
                "2029-06-15",
                "2030-01-01",
                "2030-06-16",
            )) {
                sync.prices(day, price("en/mh-1", 1))
            }

            assertThat(
                findHistory().single().readPoints().map { it.first },
            ).containsExactly("2029-06-15", "2030-01-01", "2030-06-16")
            assertThat(
                findHistory("?from=2029-01-01&to=2029-06-15").single().readPoints().map {
                    it.first
                },
            ).containsExactly("2029-06-14", "2029-06-15")
            assertThat(findHistory("?from=2030-07-01")).isEmpty()

            for (query in listOf("from=2030-01-02&to=2030-01-01", "from=2030-13-01", "to=yesterday", "to=2001-01-01")) {
                assertThat(user.get("/cards/en/mh-1/prices/history?$query").status)
                    .describedAs(query)
                    .isEqualTo(400)
            }
        }

        @Test
        fun `pages of price changes give everything once, also when prices change between them`() {
            val cards = (1..7).map { card("en/mh-1$it", "en/mh") }
            sync.cards(*cards.toTypedArray())
            sync.prices("2030-06-13", *(1..7).map { price("en/mh-1$it", 10) }.toTypedArray())

            val seen = ArrayList<Pair<String, Long>>()
            var cursor: String? = null
            var pages = 0
            do {
                val answer = fetchChanges(cursor, "&limit=3")
                answer["prices"].values().forEach { seen.add(it["card"].asString() to it["market"].asLong()) }
                cursor = answer["cursor"].asString()
                if (++pages == 1) sync.prices("2030-06-14", price("en/mh-11", 20), price("en/mh-15", 20))
            } while (answer["more"].asBoolean())

            assertThat(seen).doesNotHaveDuplicates()
            assertThat(seen.toMap().filterKeys { it != "en/mh-11" && it != "en/mh-15" }.values)
                .hasSize(5)
                .containsOnly(10L)
            assertThat(seen.toMap()["en/mh-11"]).isEqualTo(20L)
            assertThat(seen.toMap()["en/mh-15"]).isEqualTo(20L)
            assertThat(fetchChanges(cursor)["prices"].size()).isZero()
        }

        @Test
        fun `price changes can be asked for by language`() {
            sync.prices("2030-06-15", price("en/mh-1", 1), price("ja/mh-1", 3))

            val japanese = fetchChanges(query = "&language=ja")

            assertThat(japanese["prices"].values().map { it["card"].asString() }).containsExactly("ja/mh-1")
            assertThat(user.get("/changes/prices?cursor=${japanese["cursor"].asString()}").status).isEqualTo(410)
            assertThat(
                user.get("/changes/cards?language=ja&cursor=${japanese["cursor"].asString()}").status,
            ).isEqualTo(410)
        }
    }

    @Nested
    inner class Delivering {

        @Test
        fun `refuses prices for unknown cards, two for the same and amounts that aren't whole`() {
            val good = (1..80).map { price("en/mh-1", 1, version = "v$it") }
            val wrong: List<Any> =
                listOf(
                    price("en/none-1", 1),
                    price("en/mh-1", 2, version = "v1"),
                    price("en/mh-2", -1),
                    price("en/mh-2", 2_000_000_001),
                    """{"card":"en/mh-2","version":"normal","market":1.5}""",
                    """{"card":"en/mh-2","version":"normal","market":"15"}""",
                    mapOf("card" to "en/mh-2", "market" to 1),
                )

            val answer = sync.deliver("/ingest/prices?source=cardmarket&currency=EUR&day=2030-06-15", good + wrong)

            assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
            assertThat(answer.counts()).containsExactly(80, 0, 0, 0)
            assertThat(answer.refusals().map { it.second })
                .containsExactly("unknown_card", "duplicate", "invalid", "invalid", "invalid", "invalid", "invalid")
            assertThat(findLatest("en/mh-2")).isEmpty()
        }

        @Test
        fun `saves nothing of a refused delivery, also not that the source delivered`() {
            val answer =
                sync.deliver(
                    "/ingest/prices?source=cardmarket&currency=EUR&day=2030-06-15&strict=true",
                    listOf(price("en/mh-1", 1), price("en/none-1", 1)),
                )

            assertThat(answer.status).isEqualTo(422)
            assertThat(findLatest()).isEmpty()
            assertThat(fetchChanges()["sources"].size()).isZero()
        }

        @Test
        fun `refuses a day in the future and a source or currency that isn't one`() {
            fun deliverFor(query: String) = sync.deliver("/ingest/prices?$query", listOf(price("en/mh-1", 1))).status

            assertThat(deliverFor("source=cardmarket&currency=EUR&day=2030-06-16")).isEqualTo(200)
            assertThat(deliverFor("source=cardmarket&currency=EUR&day=2030-06-17")).isEqualTo(400)
            assertThat(deliverFor("source=cardmarket&currency=EUR&day=2030-02-30")).isEqualTo(400)
            assertThat(deliverFor("source=Card%20market&currency=EUR&day=2030-06-15")).isEqualTo(400)
            assertThat(deliverFor("source=cardmarket&currency=eur&day=2030-06-15")).isEqualTo(400)
            assertThat(deliverFor("source=cardmarket&day=2030-06-15")).isEqualTo(400)
        }

        @Test
        fun `takes a day of forty thousand prices in a few seconds`() {
            val cards = (1..10_000).map { card("en/big-$it", "en/big") }
            sync.sets(set("en/big"))
            sync.cards(*cards.toTypedArray())

            fun deliverDay(
                day: String,
                amount: Long,
            ): List<Int> {
                val lines =
                    cards.flatMap { card ->
                        listOf("a", "b", "c", "d").map { price(card["id"] as String, amount, version = it, low = 1) }
                    }
                val start = System.nanoTime()
                val answer = sync.prices(day, *lines.toTypedArray())
                println("40000 prices of $day in ${(System.nanoTime() - start) / 1_000_000} ms")
                return answer.counts()
            }

            assertThat(deliverDay("2030-06-13", 10)).containsExactly(40_000, 0, 0, 0)
            assertThat(deliverDay("2030-06-14", 10)).containsExactly(40_000, 0, 0, 0)
            assertThat(deliverDay("2030-06-15", 20)).containsExactly(40_000, 0, 0, 0)
            assertThat(deliverDay("2030-06-15", 30)).containsExactly(0, 40_000, 0, 0)
            assertThat(server.jdbcTemplate.queryForObject<Long>("SELECT COUNT(*) FROM price_point")).isEqualTo(120_000)
            assertThat(user.get("/changes/prices?limit=10000")["prices"].size()).isEqualTo(10_000)
        }
    }
}
