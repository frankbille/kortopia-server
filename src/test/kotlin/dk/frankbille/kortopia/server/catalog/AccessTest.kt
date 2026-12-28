package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse

private val READING = listOf(
    "/changes/cards", "/changes/prices", "/sets", "/sets/en/mh", "/cards/en/mh-1", "/sets/en/mh/prices", "/cards/en/mh-1/prices",
    "/cards/en/mh-1/prices/history", "/images/en/mh-1/large",
)
private val LOOKUPS = listOf("/cards/lookup", "/prices/lookup")
private val LISTS = listOf("/ingest/sets", "/ingest/cards", "/ingest/images")
private val DELIVERIES = listOf("/ingest/sets", "/ingest/cards", "/ingest/prices?source=a&currency=EUR&day=2030-06-15", "/ingest/images")

private fun fill(sync: Client) {
    sync.sets(set("en/mh"))
    sync.cards(card("en/mh-1"))
    sync.images("large:en/mh-1" to picture(300, 400)).saved()
}

private fun Client.statuses(paths: List<String>) = paths.map { get(it).status }

private fun Client.lookups() = LOOKUPS.map { post(it, mapOf("ids" to listOf("en/mh-1"))).status }

private fun Client.deliveries() = DELIVERIES.map { send("POST", it, "{}".toByteArray(), "application/x-ndjson").status }

class AccessTest {
    private val server = Server.shared

    /** Without the check against the contract, which doesn't list 403 for these addresses. */
    private fun status(client: Client, method: String, path: String): Int = Server.http.send(
        HttpRequest.newBuilder(URI("http://localhost:${server.port}/api/v1$path"))
            .method(method, HttpRequest.BodyPublishers.ofString("{}"))
            .header("Content-Type", "application/json").header("Authorization", "Bearer ${client.key}").build(),
        HttpResponse.BodyHandlers.discarding(),
    ).statusCode()

    @BeforeEach
    fun setUp() {
        server.reset()
        fill(server.sync())
    }

    @Test
    fun `nothing is open to somebody who isn't signed in`() {
        val anonymous = server.anonymous()

        assertThat(anonymous.statuses(READING + LISTS)).containsOnly(401)
        assertThat(anonymous.lookups()).containsOnly(401)
        assertThat(anonymous.deliveries()).containsOnly(401)
    }

    @Test
    fun `a user's key reads, and can't deliver`() {
        for (user in listOf(server.signedIn("reader"), server.admin())) {
            assertThat(user.statuses(READING)).containsOnly(200)
            assertThat(user.lookups()).containsOnly(200)
            assertThat(user.statuses(LISTS)).containsOnly(403)
            assertThat(user.deliveries()).containsOnly(403)
        }
    }

    @Test
    fun `the key that delivers can do nothing else`() {
        val sync = server.sync()

        for (path in READING + "/me" + "/admin/users") assertThat(status(sync, "GET", path)).describedAs(path).isEqualTo(403)
        for (path in LOOKUPS + "/portfolio/sync") assertThat(status(sync, "POST", path)).describedAs(path).isEqualTo(403)
    }

    @Test
    fun `with a public catalog anybody can read cards, but still not deliver or see a portfolio`() {
        Server("--kortopia.public-catalog=true").use { open ->
            open.reset()
            fill(open.sync())
            val anonymous = open.anonymous()

            assertThat(anonymous.statuses(READING)).containsOnly(200)
            assertThat(anonymous.lookups()).containsOnly(200)
            assertThat(anonymous.statuses(LISTS)).containsOnly(401)
            assertThat(anonymous.deliveries()).containsOnly(401)
            assertThat(anonymous.post("/portfolio/sync", mapOf("changes" to emptyList<Any>())).status).isEqualTo(401)
            assertThat(anonymous.get("/me").status).isEqualTo(401)
            assertThat(anonymous.get("/sets").headers.firstValue("Cache-Control")).contains("public, no-cache")
            assertThat(anonymous.get("/sets/en/mh").headers.firstValue("Cache-Control")).contains("public, no-cache")
            assertThat(anonymous.get("/images/en/mh-1/large").headers.firstValue("Cache-Control")).contains("public, no-cache")
        }
    }
}
