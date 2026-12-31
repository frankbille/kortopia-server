package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.countRows
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.replayRows
import dk.frankbille.kortopia.server.fixture.replays
import dk.frankbille.kortopia.server.fixture.scanRows
import dk.frankbille.kortopia.server.fixture.scans
import dk.frankbille.kortopia.server.fixture.sentReplay
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.fixture.taken
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ScanOwnershipTest {

    private val server = Server.shared

    @BeforeEach
    fun reset() {
        server.reset()
        server.deliverScannedCards()
    }

    private fun phoneWithScans(username: String): Client =
        server.signedIn(username).also {
            it.scans(sentScan(1), sentScan(2)).taken()
            it.replays(sentReplay(1)).taken()
        }

    private fun Client.counts() =
        get("/me/scans").let { listOf("collection", "scans", "replays").map { field -> it[field].asInt() } }

    @Test
    fun `deletes everything, and refuses what was on its way`() {
        val phone = phoneWithScans("mira")
        val other = phoneWithScans("arne")

        val deleted = phone.delete("/me/scans")

        assertThat(deleted.status).isEqualTo(200)
        assertThat(deleted["collection"].asInt()).isEqualTo(2)
        assertThat(deleted["scans"].asInt()).isZero()
        assertThat(phone.counts()).containsExactly(2, 0, 0)
        for (late in listOf(phone.scans(sentScan(1), sentScan(3)), phone.replays(sentReplay(2)))) {
            assertThat(late.status).isEqualTo(409)
            assertThat(late["code"].asString()).isEqualTo("scans_deleted")
        }
        assertThat(phone.counts()).containsExactly(2, 0, 0)
        assertThat(other.counts()).containsExactly(1, 2, 1)

        phone.scans(sentScan(3), collection = 2).taken()
        phone.replays(sentReplay(3), collection = 2).taken()
        assertThat(phone.counts()).containsExactly(2, 1, 1)
    }

    @Test
    fun `deleting when there is nothing also begins a new collection`() {
        val phone = server.signedIn("mira")

        assertThat(phone.delete("/me/scans")["collection"].asInt()).isEqualTo(2)
        assertThat(phone.scans(sentScan(1)).status).isEqualTo(409)
        assertThat(server.countRows("scan")).isZero()
    }

    @Test
    fun `another user can neither see, change nor delete them`() {
        val phone = phoneWithScans("mira")
        val scans = server.scanRows()
        val replays = server.replayRows()
        val other = server.signedIn("arne")

        assertThat(other.counts()).containsExactly(1, 0, 0)
        other.scans(sentScan(1, "revision" to 9, "truth" to "wrong")).taken()
        other.replays(sentReplay(1, "app" to "3.0")).taken()
        assertThat(other.replays(sentReplay(2))["refused"].size()).isEqualTo(1)
        other.delete("/me/scans")

        assertThat(server.scanRows()).isEqualTo(scans)
        assertThat(server.replayRows()).isEqualTo(replays)
        assertThat(phone.counts()).containsExactly(1, 2, 1)
    }

    @Test
    fun `only a signed in user gets at them, not an anonymous caller or a sync key`() {
        phoneWithScans("mira")

        for ((caller, status) in listOf(server.anonymous() to 401, server.sync() to 403)) {
            assertThat(caller.get("/me/scans").status).isEqualTo(status)
            assertThat(caller.scans(sentScan(3)).status).isEqualTo(status)
            assertThat(caller.replays(sentReplay(2)).status).isEqualTo(status)
            assertThat(caller.delete("/me/scans").status).isEqualTo(status)
        }
        assertThat(server.countRows("scan")).isEqualTo(2)
        assertThat(server.countRows("scan_replay")).isEqualTo(1)
    }

    @Test
    fun `go with the user when the user is deleted`() {
        val phone = phoneWithScans("mira")
        val id = phone.get("/me")["id"].asString()

        assertThat(server.admin().delete("/admin/users/$id").status).isEqualTo(204)

        assertThat(listOf("scan", "scan_replay", "scan_collection").map(server::countRows)).containsOnly(0L)
        assertThat(phone.scans(sentScan(1)).status).isEqualTo(401)
        assertThat(phone.get("/me/scans").status).isEqualTo(401)
    }

    @Test
    fun `a server that takes none says so, and still shows and deletes`() {
        Server("--kortopia.scan-results=false").use { off ->
            off.deliverScannedCards()
            val phone = off.signedIn("mira")

            assertThat(off.anonymous().get("/server")["scanResults"].asBoolean()).isFalse()
            for (refused in listOf(phone.scans(sentScan(1)), phone.replays(sentReplay(1)))) {
                assertThat(refused.status).isEqualTo(403)
                assertThat(refused["code"].asString()).isEqualTo("scans_off")
            }
            assertThat(off.countRows("scan")).isZero()
            val mine = phone.get("/me/scans")
            assertThat(mine.status).isEqualTo(200)
            assertThat(mine["receiving"].asBoolean()).isFalse()
            assertThat(phone.delete("/me/scans")["collection"].asInt()).isEqualTo(2)
        }
    }
}
