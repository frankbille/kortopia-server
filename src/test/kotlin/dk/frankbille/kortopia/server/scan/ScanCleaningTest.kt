package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.TestClock
import dk.frankbille.kortopia.server.fixture.countRows
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.eventually
import dk.frankbille.kortopia.server.fixture.replayRows
import dk.frankbille.kortopia.server.fixture.replays
import dk.frankbille.kortopia.server.fixture.scanId
import dk.frankbille.kortopia.server.fixture.scanRows
import dk.frankbille.kortopia.server.fixture.scans
import dk.frankbille.kortopia.server.fixture.sentReplay
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.fixture.taken
import dk.frankbille.kortopia.server.housekeeping.HousekeepingService
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ScanCleaningTest {

    private val server = Server.shared

    private val now = TestClock.START.toEpochMilli()

    @BeforeEach
    fun reset() {
        server.reset()
        server.deliverScannedCards()
    }

    @Test
    fun `of more than a user may have, the oldest go`() {
        Server("--kortopia.scans-per-user=5").use { small ->
            small.deliverScannedCards()
            val other = small.signedIn("arne")
            other.scans(sentScan(1, "at" to now - 1_000_000), sentScan(2), sentScan(3)).taken()
            val phone = small.signedIn("mira")

            // The higher the number, the older the scan, so that neither the ids nor the order of arrival decide.
            phone.scans(*(1..12).map { sentScan(it, "at" to now - it * 1000) }.toTypedArray()).taken()

            eventually { assertThat(phone.get("/me/scans")["scans"].asInt()).isEqualTo(5) }
            assertThat(phone.get("/me/scans")["mostScans"].asInt()).isEqualTo(5)
            assertThat(findScanIds(small, "mira")).containsExactlyElementsOf((1..5).map(::scanId))
            assertThat(other.get("/me/scans")["scans"].asInt()).isEqualTo(3)

            for (app in listOf("2.0", "2.1", "2.2")) {
                small.clock.forward(Duration.ofSeconds(1))
                phone.replays(*(1..5).map { sentReplay(it, "app" to app) }.toTypedArray()).taken()
            }

            eventually { assertThat(phone.get("/me/scans")["replays"].asInt()).isEqualTo(5) }
            assertThat(small.replayRows().map { it["app"] }).containsOnly("2.2")
            assertThat(phone.get("/me/scans")["scans"].asInt()).isEqualTo(5)
        }
    }

    private fun findScanIds(
        of: Server,
        username: String,
    ) = of.jdbcTemplate.queryForList(
        "SELECT scan.id FROM scan JOIN app_user ON app_user.id = scan.user_id WHERE username = ? ORDER BY scan.id",
        String::class.java,
        username,
    )

    @Test
    fun `scans that are too old go, with their replays`() {
        val phone = server.signedIn("mira")
        val old = now - Duration.ofDays(360).toMillis()
        // More than are deleted at once.
        for (hundred in (1..1200).chunked(100)) {
            phone.scans(*hundred.map { sentScan(it, "at" to old) }.toTypedArray()).taken()
        }
        phone.replays(*(1..100).map { sentReplay(it) }.toTypedArray()).taken()
        phone.scans(sentScan(2000)).taken()
        phone.replays(sentReplay(2000)).taken()

        server.clock.forward(Duration.ofDays(10))
        server.bean<HousekeepingService>().run()

        eventually { assertThat(server.countRows("scan")).isEqualTo(1) }
        assertThat(server.scanRows().single()["id"]).isEqualTo(scanId(2000))
        assertThat(server.replayRows().map { it["scan_id"] }).containsExactly(scanId(2000))
    }

    @Test
    fun `the portfolio doesn't wait for one who writes scans`() {
        val phone = server.signedIn("mira")
        val userId = phone.get("/me")["id"].asString()
        val portfolio = Phone(phone)
        val statements =
            listOf(
                // The first time, when the row is made.
                "INSERT INTO scan_collection (user_id, number) VALUES (?, 1)",
                "UPDATE scan_collection SET number = number WHERE user_id = ?",
            )
        val threads = Executors.newFixedThreadPool(2)
        try {
            for (statement in statements) {
                val isHeld = CountDownLatch(1)
                val letGo = CountDownLatch(1)
                val holder =
                    threads.submit {
                        server.transaction.executeWithoutResult {
                            server.jdbcTemplate.update(statement, userId)
                            isHeld.countDown()
                            letGo.await(20, TimeUnit.SECONDS)
                        }
                    }
                val sent =
                    try {
                        assertThat(isHeld.await(10, TimeUnit.SECONDS)).isTrue()
                        val synced = threads.submit { assertThat(portfolio.sync(add())).isEmpty() }
                        synced.get(5, TimeUnit.SECONDS)
                        // And scans do wait, so the row is in fact held.
                        val sent = threads.submit<Int> { phone.scans(sentScan(1)).status }
                        Thread.sleep(200)
                        assertThat(sent.isDone).isFalse()
                        sent
                    } finally {
                        letGo.countDown()
                        holder.get()
                    }
                assertThat(sent.get()).isEqualTo(200)
            }
        } finally {
            threads.shutdown()
        }
        assertThat(portfolio.copies).hasSize(2)
    }
}
