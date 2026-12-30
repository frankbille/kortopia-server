package dk.frankbille.kortopia.server.backoffice.delivery

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.fingerprintLine
import dk.frankbille.kortopia.server.fixture.fingerprints
import dk.frankbille.kortopia.server.fixture.gzip
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.housekeeping.HousekeepingService
import dk.frankbille.kortopia.server.synckey.SyncKeyRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.net.Socket
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

class DeliveryPagesTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun later(by: Duration = Duration.ofSeconds(1)) = server.clock.forward(by)

    private fun list(query: String = "") = Backoffice.signedIn().get("/backoffice/deliveries$query")

    /** The rows of the list without the headings, newest first. */
    private fun listed(query: String = "") = list(query).rows.drop(1)

    /** The page of each delivery in the list, newest first. */
    private fun pages(): List<Page> {
        val browser = Backoffice.signedIn()
        val links = browser.get("/backoffice/deliveries").links.filter { it.startsWith("/backoffice/deliveries/") }
        return links.map { browser.get(it) }
    }

    private fun catalog(cards: Int = 2) {
        sync.sets(set("en/moss1"))
        later()
        sync.cards(*(1..cards).map { card("en/moss1-$it") }.toTypedArray())
        later()
    }

    private fun cardsNow() = server.signedIn("reader").get("/sets/en/moss1")["cards"].size()

    private fun count(table: String) =
        server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $table", Long::class.java)!!

    @Nested
    inner class TheList {

        @Test
        fun `each delivery that is saved is listed, newest first, with its key and numbers`() {
            val nightly = Client(server, server.createSyncKey("nightly").key)
            nightly.sets(set("en/moss1"), set("en/moss2"))
            later()
            nightly.cards(card("en/moss1-1"), card("en/moss1-2"), card("en/moss1-3"))
            later()
            nightly.cards(
                card("en/moss1-1"),
                card("en/moss1-2", "en/moss1", "name" to "Gravelit"),
                removed("en/moss1-3"),
                card("en/moss1-4"),
            )
            later()
            nightly.prices("2030-06-14", price("en/moss1-1", 100))
            later()
            nightly.images("large:en/moss1-1" to picture(100, 140))
            later()
            val some = (1..19).map { card("en/moss1-$it") } + card("en/gone-1", "en/gone")
            assertThat(nightly.deliver("/ingest/cards", some).status).isEqualTo(200)

            val rows = listed()

            assertThat(rows.map { it[1] }).allMatch { it.endsWith("by nightly") }
            assertThat(rows.map { it[1].substringBefore(" by ") })
                .containsExactly("Cards", "Pictures", "Prices cardmarket, EUR, 2030-06-14", "Cards", "Cards", "Sets")
            assertThat(rows.map { it.subList(2, 7) }.drop(1)).containsExactly(
                listOf("1", "0", "0", "0", "0"),
                listOf("1", "0", "0", "0", "0"),
                listOf("1", "1", "1", "1", "0"),
                listOf("3", "0", "0", "0", "0"),
                listOf("2", "0", "0", "0", "0"),
            )
            assertThat(rows[0][6]).isEqualTo("1")
            assertThat(rows.map { it[0] }).containsOnly("15 June 2030, 14:00")
            val page = pages().first()
            assertThat(page.text).contains("Saved", "By the key nightly").doesNotContain("Nothing was saved")
            val cells =
                page.rows
                    .drop(1)
                    .single()
                    .take(2)
            assertThat(cells).containsExactly("20", "en/gone-1")
            assertThat(page.rows.drop(1).single()[2]).endsWith("unknown_set")
        }

        @Test
        fun `the list can be narrowed to what has something refused or not saved`() {
            sync.sets(set("en/moss1"))
            later()
            sync.deliver("/ingest/sets", (1..19).map { set("en/s$it") } + "x")
            later()
            sync.deliver("/ingest/prices?source=Bad&currency=EUR&day=2030-06-14", emptyList())

            val all = list()
            val trouble = list("?show=trouble")

            assertThat(all.text).contains("All 3", "With something refused or not saved 2")
            assertThat(all.rows.drop(1)).hasSize(3)
            assertThat(trouble.rows.drop(1).map { it[1].substringBefore(' ') }).containsExactly("Prices", "Sets")
        }

        @Test
        fun `a long list has pages, and each delivery is on one of them`() {
            repeat(51) {
                sync.sets()
                later(Duration.ofMinutes(1))
            }

            val first = list()
            val second = list("?page=2")

            assertThat(first.rows.drop(1)).hasSize(50)
            assertThat(first.text).contains("Page 1 of 2", "51 in total")
            assertThat(second.rows.drop(1).map { it[0] }).containsExactly("15 June 2030, 14:00")
        }

        @Test
        fun `a delivery keeps the name of a key that has been withdrawn`() {
            val key = server.createSyncKey("old laptop")
            Client(server, key.key).sets(set("en/moss1"))
            server.bean<SyncKeyRepository>().deleteById(key.id)

            assertThat(listed().single()[1]).isEqualTo("Sets by old laptop")
            assertThat(pages().single().text).contains("By the key old laptop")
        }
    }

    @Nested
    inner class OneDelivery {

        @Test
        fun `a delivery where nothing was saved is remembered with why, and changes nothing`() {
            catalog(150)
            val many = (151..170).map { card("en/moss1-$it") }
            assertThat(sync.deliver("/ingest/cards?strict=true", many + "x").status).isEqualTo(422)
            later()
            assertThat(sync.deliver("/ingest/cards", many.take(5) + "x").status).isEqualTo(422)
            later()
            assertThat(sync.deliver("/ingest/cards", (1..101).map { removed("en/moss1-$it") }).status).isEqualTo(422)
            later()
            val zipped = gzip((151..3000).joinToString("\n") { Answer.mapper.writeValueAsString(card("en/moss1-$it")) })
            val cut =
                sync.send(
                    "POST",
                    "/ingest/cards",
                    zipped.copyOf(zipped.size / 2),
                    "application/x-ndjson",
                    "Content-Encoding" to "gzip",
                )
            assertThat(cut.status).isEqualTo(400)
            later()
            assertThat(sync.deliver("/ingest/prices?source=Bad&currency=EUR&day=2030-06-14", emptyList()).status)
                .isEqualTo(400)
            later()
            assertThat(sync.images(*Array(201) { "large:en/moss1-$it" to "x".toByteArray() }).status).isEqualTo(413)

            val whats = listed().map { it[1].substringBefore(" by test") to it[1].substringAfter("by test ", "") }

            assertThat(whats.take(6)).containsExactly(
                "Pictures" to "Nothing saved. At most 200 files in a request",
                "Prices" to "Nothing saved. 'source' may have a-z, 0-9 and -",
                "Cards" to "Nothing saved. The gzip data is broken or cut off",
                "Cards" to "Nothing saved. It would have removed more than the program said",
                "Cards" to "Nothing saved. More than 10% was refused",
                "Cards" to "Nothing saved. Something was refused, and the program asked for all or nothing",
            )
            assertThat(listed()[5].subList(2, 7)).containsExactly("20", "0", "0", "0", "1")
            assertThat(listed()[3].subList(2, 7)).containsExactly("0", "0", "0", "101", "0")
            assertThat(pages().first().text)
                .contains("Nothing was saved.", "At most 200 files in a request.", "what would have been")
            assertThat(cardsNow()).isEqualTo(150)
        }

        @Test
        fun `a delivery that is broken off on the way is remembered as interrupted`() {
            Socket("localhost", server.port).use { socket ->
                val head =
                    "POST /api/v1/ingest/sets HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer ${sync.key}\r\n" +
                        "Content-Type: application/x-ndjson\r\nContent-Length: 1000\r\n\r\n"
                socket.getOutputStream().write(
                    (head + """{"id":"en/moss1","name":"Moss Hollow"}""" + "\n").toByteArray(),
                )
                socket.getOutputStream().flush()
                socket.shutdownOutput()
                socket.soTimeout = 10_000
                runCatching { socket.getInputStream().readAllBytes() }
            }
            val until = System.nanoTime() + Duration.ofSeconds(10).toNanos()
            while (count("delivery") == 0L && System.nanoTime() < until) Thread.sleep(10)

            assertThat(listed().single()[1])
                .isEqualTo("Sets by test Nothing saved. The connection was lost before all had come")
            assertThat(server.signedIn("reader").get("/sets")["sets"].size()).isZero()
        }

        @Test
        fun `only the first hundred refused lines are on the page, which says so`() {
            sync.deliver("/ingest/sets", List(240) { "x" })

            val page = pages().single()

            assertThat(page.text).contains("The first 100 of 240.", "Refused 240")
            val lines = page.rows.drop(1)
            assertThat(lines.map { it[0] }).isEqualTo((1..100).map { "$it" })
            assertThat(lines.first()).containsExactly("1", "–", "The line isn't a JSON object invalid")
        }

        @Test
        fun `there is no page for a delivery that isn't known`() {
            assertThat(Backoffice.signedIn().get("/backoffice/deliveries/nothing").status).isEqualTo(404)
        }

        @Test
        fun `nothing secret is remembered of refused lines, and the delivery gets its answer`() {
            val key = sync.key!!
            val email = "mira@example.org"

            fun field(name: String) = """{"id":"en/moss1-900","$name":1}"""
            val huge = "y".repeat(100_000)
            val bad: List<Any> =
                listOf(
                    card("en/$key", "en/moss1", "name" to 7),
                    card("en/$email", "en/moss1", "name" to 7),
                    field(key),
                    field(email),
                    field("a\\u0000b"),
                    field("a\\ud800b"),
                    field(huge),
                    card("en/$huge", "en/moss1"),
                    card("en/a\\u0000$key", "en/moss1", "name" to 7),
                )
            sync.sets(set("en/moss1"))
            later()

            val notSaved = sync.deliver("/ingest/cards", bad)
            later()
            val saved = sync.deliver("/ingest/cards", (1..100).map { card("en/moss1-$it") } + bad)

            assertThat(notSaved.status).isEqualTo(422)
            assertThat(saved.status).isEqualTo(200)
            for (answer in listOf(notSaved, saved)) {
                assertThat(answer["refusedCount"].asInt()).isEqualTo(bad.size)
                assertThat(answer["refused"][0]["id"].asString()).isEqualTo("en/$key")
                assertThat(answer["refused"][3]["detail"].asString()).isEqualTo("There is no field called '(an email)'")
            }
            val kept =
                server.jdbcTemplate.queryForList("SELECT * FROM delivery") +
                    server.jdbcTemplate.queryForList("SELECT * FROM delivery_refused")
            val texts = kept.flatMap { it.values }.filterIsInstance<String>()
            assertThat(texts).allMatch { it.length <= 200 && key !in it && email !in it && key.drop(4).take(20) !in it }
            assertThat(count("delivery_refused")).isEqualTo(2L * bad.size)
            val seen = pages().take(2).map { it.html } + list().html
            assertThat(seen).allMatch { key !in it && email !in it && key.drop(4).take(20) !in it }
            assertThat(pages().first().text).contains("en/(a key)", "en/(an email)")
        }
    }

    @Nested
    inner class Pictures {

        /** added, unchanged and refused of each row of pictures, after its requests, oldest first. */
        private fun pictureRows(): List<List<Int>> =
            server.jdbcTemplate.query(
                "SELECT requests, added, unchanged, refused FROM delivery WHERE kind = 'images' ORDER BY began_at, id",
            ) { rs, _ -> (1..4).map(rs::getInt) }

        @Test
        fun `pictures that follow each other are one line, until a pause, another key or another outcome`() {
            catalog()
            val one = picture(100, 140)
            sync.images("large:en/moss1-1" to one)
            later(Duration.ofMinutes(10))
            sync.images("large:en/moss1-2" to one)
            later(Duration.ofMinutes(10))
            sync.images("large:en/moss1-1" to one)
            assertThat(listed().first()[1]).isEqualTo("Pictures 3 requests in a row by test")
            assertThat(pages().first().text).contains("Requests 3", "Ended 15 June 2030, 14:20")

            later(Duration.ofMinutes(10).plusMillis(1))
            sync.images("large:en/moss1-1" to one)
            later()
            server.sync().images("large:en/moss1-1" to one)
            later()
            sync.images("large:en/none-1" to one)

            assertThat(pictureRows())
                .containsExactly(listOf(3, 2, 1, 0), listOf(1, 0, 1, 0), listOf(1, 0, 1, 0), listOf(1, 0, 0, 1))
        }

        @Test
        fun `a line of pictures goes on for no more than a day`() {
            catalog()
            val one = picture(20, 28)
            repeat(160) {
                sync.images("large:en/moss1-1" to one)
                later(Duration.ofMinutes(9))
            }
            sync.images("large:en/moss1-1" to one)

            assertThat(pictureRows().map { it[0] }).containsExactly(160, 1)
        }

        @Test
        fun `refused files of several requests are numbered on, and only a hundred are kept`() {
            val bad = Array(60) { "large:en/none-$it" to "x".toByteArray() }
            repeat(3) { assertThat(sync.images(*bad).status).isEqualTo(422) }

            val page = pages().single()

            assertThat(page.text).contains("The first 100 of 180.", "Requests 3")
            assertThat(page.rows.drop(1).map { it[0].toInt() }).isEqualTo((1..60) + (1..40))
            val numbers =
                server.jdbcTemplate.queryForList("SELECT number FROM delivery_refused ORDER BY number", Int::class.java)
            assertThat(numbers).isEqualTo((1..100).toList())
        }

        private fun atOnce(work: () -> Answer): List<Int> {
            val threads = Executors.newFixedThreadPool(8)
            try {
                return (1..8).map { CompletableFuture.supplyAsync({ work().status }, threads) }.map { it.join() }
            } finally {
                threads.shutdown()
            }
        }

        @Test
        fun `requests with pictures at the same time all count`() {
            catalog()
            val one = picture(100, 140)
            val client = sync
            client.images("large:en/moss1-1" to one)

            assertThat(atOnce { client.images("large:en/moss1-1" to one) }).containsOnly(200)
            assertThat(atOnce { client.images("large:en/none-1" to one) }).containsOnly(422)

            val rows = pictureRows()
            assertThat(rows.sumOf { it[0] }).isEqualTo(17)
            assertThat(rows.sumOf { it[1] + it[2] }).isEqualTo(9)
            assertThat(rows.sumOf { it[3] }).isEqualTo(8)
            assertThat(count("delivery_refused")).isEqualTo(8)
        }
    }

    @Nested
    inner class Fingerprints {

        @Test
        fun `fingerprints that follow each other are one line`() {
            catalog()
            sync.fingerprints(fingerprintLine("en/moss1-1", 1))
            later()
            sync.fingerprints(fingerprintLine("en/moss1-2", 1))

            val row = listed().first()
            assertThat(row[1]).isEqualTo("Fingerprints 2 requests in a row by test")
            assertThat(row[2]).isEqualTo("2")
            assertThat(pages().first().text).contains("Fingerprints", "Requests 2")
            assertThat(list().text).contains("Pictures and fingerprints are sent a few at a time")
        }

        @Test
        fun `a refused fingerprint has the number of its line`() {
            catalog()
            val method = "/ingest/fingerprints?method=${FingerprintMethod.NEWEST.id}"
            repeat(
                2,
            ) { assertThat(sync.deliver(method, listOf(fingerprintLine("en/none-1", 1))).status).isEqualTo(422) }

            val page = pages().first()

            assertThat(page.rows.first().first()).isEqualTo("Line")
            assertThat(page.text).contains("The number is the line's place in its own request.")
        }
    }

    @Nested
    inner class OldDeliveries {

        @Test
        fun `deliveries older than a year are deleted, with their refused lines`() {
            sync.deliver("/ingest/sets", listOf("x"))
            later(Duration.ofDays(2))
            sync.sets(set("en/moss1"))
            later(Duration.ofDays(364))

            server.bean<HousekeepingService>().run()

            assertThat(count("delivery")).isEqualTo(1)
            assertThat(count("delivery_refused")).isZero()
            assertThat(listed().single()[6]).isEqualTo("0")
        }

        @Test
        fun `only the newest ten thousand deliveries are kept`() {
            val now = server.clock.millis()
            server.jdbcTemplate.batchUpdate(
                "INSERT INTO delivery (id, kind, key_id, key_name, began_at, ended_at, requests, outcome, " +
                    "added, changed, unchanged, removed, refused) " +
                    "VALUES (?, 'sets', 'k', 'test', ?, ?, 1, 'saved', 0, 0, 0, 0, 0)",
                (1..10_003).map { arrayOf<Any>("d$it", now - 20_000 + it, now) },
            )

            server.bean<HousekeepingService>().run()

            assertThat(count("delivery")).isEqualTo(10_000)
            assertThat(server.jdbcTemplate.queryForObject("SELECT MIN(began_at) FROM delivery", Long::class.java))
                .isEqualTo(now - 20_000 + 4)
            assertThat(list().text).contains("10,000 in total")
        }
    }
}
