package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Who sees whose portfolio, and what holds when much happens at once or something breaks. */
class PortfolioSafetyTest {
    private val server = Server.shared

    @BeforeEach
    fun reset() = server.reset()

    private fun phone(device: String = "one", user: String = "anna") = Phone(server.signedIn(user, device))

    @Test
    fun `another user can't read, change, remove, restore or detect a copy`() {
        val owner = phone(user = "anna")
        val other = phone(user = "bert")
        val copy = add(condition = "mint")
        val removed = add()
        val removal = remove(removed.copyId)
        owner.sync(copy, removed, removal)

        other.sync()
        assertThat(other.copies).isEmpty()
        // The same answers as for ids that nobody has.
        val refused = other.sync(alter(copy.copyId, condition = "torn"), remove(copy.copyId), restore(removed.copyId))
        val nobody = other.sync(alter(newId(), condition = "torn"), remove(newId()), restore(newId()))
        assertThat(refused.map { it.get("code").asString() to it.get("detail").asString() })
            .isEqualTo(nobody.map { it.get("code").asString() to it.get("detail").asString() })
            .hasSize(3)
        assertThat(owner.fresh()).containsExactly(java.util.Map.entry(copy.copyId, Local("en/moss-1", "normal", "mint")))

        // The same ids are a copy and a change of their own.
        val answer = other.send(listOf(add(removed.copyId, version = "reverse"), add(copy.copyId, version = "reverse", id = removal["id"] as String)))
        assertThat(answer["refused"].toList()).isEmpty()
        assertThat(answer["removed"].toList()).isEmpty()
        assertThat(other.fresh().values.map { it.version }).containsExactly("reverse", "reverse")
        assertThat(owner.fresh()[copy.copyId]!!.version).isEqualTo("normal")
    }

    @Test
    fun `another user's cursor is expired, and saves nothing`() {
        val owner = phone(user = "anna")
        owner.sync(add())
        for (other in listOf(phone(user = "bert"), Phone(server.admin()))) {
            other.cursor = owner.cursor
            val answer = other.send(listOf(add()))
            assertThat(answer.status).isEqualTo(410)
            other.cursor = null
            assertThat(other.fresh()).isEmpty()
        }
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

    @Test
    fun `nobody without a user's session gets to a portfolio`() {
        val body = Answer.mapper.writeValueAsString(mapOf("changes" to listOf(add()), "entries" to emptyList<Any>()))
        for ((client, status) in listOf(server.anonymous() to 401, server.sync() to 403)) {
            for (path in listOf("/portfolio/sync", "/portfolio/import")) {
                // Sent directly: the contract doesn't write down 403 here.
                assertThat(post(client, path, body)).isEqualTo(status)
            }
        }
    }

    private fun post(client: Client, path: String, body: String): Int {
        val request = HttpRequest.newBuilder(URI("http://localhost:${server.port}/api/v1$path"))
            .header("Content-Type", "application/json").timeout(Duration.ofSeconds(60)).POST(HttpRequest.BodyPublishers.ofString(body))
        if (client.key != null) request.header("Authorization", "Bearer ${client.key}")
        return Server.http.send(request.build(), BodyHandlers.ofString()).statusCode()
    }

    @Test
    fun `deleting a user removes every row of their portfolio`() {
        val one = phone(user = "anna")
        val other = phone(user = "bert")
        val copy = add()
        one.sync(copy, add(), remove(copy.copyId))
        other.sync(add())
        assertThat(one.client.post("/me/delete", emptyMap<String, Any>()).status).isEqualTo(204)
        assertThat(rows("portfolio_copy")).isEqualTo(1)
        assertThat(rows("portfolio_change")).isEqualTo(1)
    }

    private fun rows(table: String) = server.db.jdbc.queryForObject("SELECT COUNT(*) FROM $table", Int::class.java)

    @Test
    fun `a trade is saved whole or not at all`() {
        val one = phone()
        val given = add()
        one.sync(given)
        val before = one.cursor
        // Makes the last thing a request writes fail: two changes of one request have the same time of arrival. The copies have been written by then.
        server.db.jdbc.update("DELETE FROM portfolio_change")
        server.db.jdbc.execute("CREATE UNIQUE INDEX test_failure ON portfolio_change (received_at)")
        val got = add()
        val trade = listOf(remove(given.copyId), got)
        try {
            // Sent directly: the contract has no 500, and the client would say so.
            assertThat(post(one.client, "/portfolio/sync", Answer.mapper.writeValueAsString(mapOf("changes" to trade)))).isEqualTo(500)
        } finally {
            server.db.jdbc.execute("DROP INDEX test_failure")
        }
        assertThat(one.fresh()).containsOnlyKeys(given.copyId)
        one.cursor = before
        assertThat(one.send()["cursor"].asString()).isEqualTo(before)
        one.syncAll(trade)
        assertThat(one.fresh()).containsOnlyKeys(got.copyId)
    }

    @Test
    fun `many requests at once lose and double nothing, and a reader misses no change`() {
        val writers = 8
        val rounds = 15
        val pool = Executors.newFixedThreadPool(writers + 3)
        val done = AtomicBoolean()
        try {
            val readers = List(3) { number ->
                val reader = phone("reader$number")
                pool.submit<Phone> {
                    while (!done.get()) reader.sync(limit = 7)
                    reader.sync(limit = 7)
                    reader
                }
            }
            val expected = List(writers) { number ->
                val writer = phone("writer$number")
                pool.submit<Set<String>> {
                    val mine = mutableSetOf<String>()
                    repeat(rounds) {
                        val added = List(4) { add() }
                        // Sent twice at the same time now and then, as after an answer that was slow to come.
                        val changes = added + remove(added[0].copyId) + alter(added[1].copyId, condition = "worn")
                        val again = if (it % 5 == 0) sendToo(writer.client, changes) else null
                        assertThat(writer.send(changes, limit = 1)["refused"].toList()).isEmpty()
                        again?.let { status -> assertThat(status.get()).isEqualTo(200) }
                        mine += added.drop(1).map { change -> change.copyId }
                    }
                    mine
                }
            }.flatMap { it.get() }.toSet()
            done.set(true)

            val all = phone("check").fresh()
            assertThat(all.keys).isEqualTo(expected)
            assertThat(all.values.count { it.condition == "worn" }).isEqualTo(writers * rounds)
            for (reader in readers) assertThat(reader.get().copies).isEqualTo(all)
        } finally {
            done.set(true)
            pool.shutdownNow()
        }
    }

    private fun sendToo(client: Client, changes: List<Any>) = CompletableFuture.supplyAsync {
        client.post("/portfolio/sync", mapOf("changes" to changes)).status
    }
}
