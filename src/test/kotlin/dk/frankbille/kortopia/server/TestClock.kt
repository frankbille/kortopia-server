package dk.frankbille.kortopia.server

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Time stands still, until a test moves it. */
class TestClock : Clock() {

    @Volatile
    var now: Instant = START

    override fun instant() = now

    override fun getZone() = ZoneOffset.UTC

    override fun withZone(zone: ZoneId?) = this

    fun forward(by: Duration) {
        now += by
    }

    companion object {

        val START: Instant = Instant.parse("2030-06-15T12:00:00Z")
    }
}
