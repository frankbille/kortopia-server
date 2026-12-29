package dk.frankbille.kortopia.contract.running

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/** What the one who runs the server, and the app, are told when all is well and when it isn't. */
class HealthTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Actuator {

        @Test
        fun `the health is up`() {
            val answer = server.anonymous().getAt("/actuator/health")

            kept.compare("running/health-up", answer)
        }

        @Test
        fun `nothing else of the actuator is given out`() {
            for (address in listOf("/actuator", "/actuator/env", "/actuator/info", "/actuator/shutdown")) {
                assertThat(server.anonymous().getAt(address).status).describedAs(address).isEqualTo(401)
                assertThat(server.administrator().getAt(address).status).describedAs(address).isEqualTo(403)
            }
        }
    }

    @Test
    fun `while the database is away the health is down, and nobody is signed out`() {
        val phone = server.administrator()

        server.database.shut()
        // The server waits half a minute for a connection, so both are asked at the same time.
        val (health, me) = try {
            Executors.newVirtualThreadPerTaskExecutor().use { threads ->
                val askForHealth = { server.anonymous().getAt("/actuator/health") }
                val healthLater = CompletableFuture.supplyAsync(askForHealth, threads)
                val meLater = CompletableFuture.supplyAsync({ phone.get("/me") }, threads)
                healthLater.join() to meLater.join()
            }
        } finally {
            server.database.open()
        }

        kept.compare("running/health-down", health)
        kept.compare("running/database-away", me)
        server.waitUntil("the health is up again") { server.anonymous().getAt("/actuator/health").status == 200 }
        phone.get("/me").expect(200)
    }

    @Test
    fun `something that goes wrong inside is answered without saying what`() {
        val administrator = server.administrator()

        server.database.update("ALTER TABLE sync_key RENAME TO sync_key_away")
        val answer = try {
            administrator.get("/admin/sync-keys")
        } finally {
            server.database.update("ALTER TABLE sync_key_away RENAME TO sync_key")
        }

        kept.compare("running/failed", answer)
    }
}
