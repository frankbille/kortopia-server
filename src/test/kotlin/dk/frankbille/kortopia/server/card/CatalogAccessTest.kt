package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.saved
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate

private val READING =
    listOf(
        "/changes/cards",
        "/changes/prices",
        "/changes/fingerprints?method=vision2-crop1",
        "/sets",
        "/sets/en/mh",
        "/cards/en/mh-1",
        "/sets/en/mh/prices",
        "/cards/en/mh-1/prices",
        "/cards/en/mh-1/prices/history",
        "/images/en/mh-1/large",
        "/rates",
        "/rates/history",
    )
private val LOOKUPS = listOf("/cards/lookup", "/prices/lookup")
private val LISTS =
    listOf("/ingest/sets", "/ingest/cards", "/ingest/images", "/ingest/fingerprints?method=vision2-crop1")
private val DELIVERIES =
    listOf(
        "/ingest/sets",
        "/ingest/cards",
        "/ingest/prices?source=a&currency=EUR&day=2030-06-15",
        "/ingest/images",
        "/ingest/fingerprints?method=vision2-crop1",
    )

private fun fill(server: Server) {
    val sync = server.sync()
    val day = LocalDate.parse("2030-06-14").toEpochDay()
    server.transaction.executeWithoutResult {
        server.jdbcTemplate.update(
            "INSERT INTO exchange_rate (day, rates) VALUES (?, ?)",
            day,
            """{"DKK":8,"EUR":1,"USD":1.25}""",
        )
    }
    sync.sets(set("en/mh"))
    sync.cards(card("en/mh-1"))
    sync.images("large:en/mh-1" to picture(300, 400)).saved()
}

private fun Client.readStatuses(paths: List<String>) = paths.map { get(it).status }

private fun Client.lookUpStatuses() = LOOKUPS.map { post(it, mapOf("ids" to listOf("en/mh-1"))).status }

private fun Client.deliverStatuses() =
    DELIVERIES.map { send("POST", it, "{}".toByteArray(), "application/x-ndjson").status }

class CatalogAccessTest {

    private val server = Server.shared

    @BeforeEach
    fun setUp() {
        server.reset()
        fill(server)
    }

    @Test
    fun `nothing is open to somebody who isn't signed in`() {
        val anonymous = server.anonymous()

        assertThat(anonymous.readStatuses(READING + LISTS)).containsOnly(401)
        assertThat(anonymous.lookUpStatuses()).containsOnly(401)
        assertThat(anonymous.deliverStatuses()).containsOnly(401)
    }

    @Test
    fun `a user's key reads, and can't deliver`() {
        for (user in listOf(server.signedIn("reader"), server.admin())) {
            assertThat(user.readStatuses(READING)).containsOnly(200)
            assertThat(user.lookUpStatuses()).containsOnly(200)
            assertThat(user.readStatuses(LISTS)).containsOnly(403)
            assertThat(user.deliverStatuses()).containsOnly(403)
        }
    }

    @Test
    fun `the key that delivers can do nothing else`() {
        val sync = server.sync()

        for (path in READING + "/me" + "/admin/users") {
            assertThat(sync.get(path).status)
                .describedAs(path)
                .isEqualTo(403)
        }
        assertThat(sync.lookUpStatuses()).containsOnly(403)
        assertThat(sync.post("/portfolio/sync", mapOf("changes" to emptyList<Any>())).status).isEqualTo(403)
    }

    @Test
    fun `with a public catalog anybody can read cards, but still not deliver or see a portfolio`() {
        Server("--kortopia.public-catalog=true").use { open ->
            open.reset()
            fill(open)
            val anonymous = open.anonymous()

            assertThat(anonymous.readStatuses(READING)).containsOnly(200)
            assertThat(anonymous.lookUpStatuses()).containsOnly(200)
            assertThat(anonymous.readStatuses(LISTS)).containsOnly(401)
            assertThat(anonymous.deliverStatuses()).containsOnly(401)
            assertThat(anonymous.post("/portfolio/sync", mapOf("changes" to emptyList<Any>())).status).isEqualTo(401)
            assertThat(anonymous.get("/me").status).isEqualTo(401)
            assertThat(anonymous.get("/sets").headers.firstValue("Cache-Control")).contains("public, no-cache")
            assertThat(anonymous.get("/sets/en/mh").headers.firstValue("Cache-Control")).contains("public, no-cache")
            assertThat(anonymous.get("/rates").headers.firstValue("Cache-Control")).contains("public, no-cache")
            assertThat(anonymous.get("/rates/history").headers.firstValue("Cache-Control")).contains("public, no-cache")
            assertThat(anonymous.get("/images/en/mh-1/large").headers.firstValue("Cache-Control"))
                .contains("public, no-cache")
        }
    }
}
