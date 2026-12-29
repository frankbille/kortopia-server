package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.Server
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Duration
import java.time.Instant

/** When the server asks for rates, and what it does when that goes wrong. Everything here is made up. */
@ExtendWith(OutputCaptureExtension::class)
class ExchangeRateSchedulerTest {

    private fun withBank(test: (FakeBank, Server) -> Unit) =
        FakeBank().use { bank ->
            Server("--kortopia.exchange-rates=true", "--kortopia.exchange-rates-url=${bank.url}").use { test(bank, it) }
        }

    private fun Server.fetch(at: String? = null) {
        if (at != null) clock.now = Instant.parse(at)
        bean<ExchangeRateScheduler>().fetchWhenExpected()
    }

    /** Looks every 10 minutes, as the server does, and says when something was asked. */
    private fun Server.stepUntil(
        end: String,
        bank: FakeBank,
    ): List<Instant> {
        val asked = ArrayList<Instant>()
        while (clock.now + Duration.ofMinutes(10) <= Instant.parse(end)) {
            clock.forward(Duration.ofMinutes(10))
            val before = bank.requests.size
            fetch()
            repeat(bank.requests.size - before) { asked += clock.now }
        }
        return asked
    }

    private fun Server.findDays() = bean<ExchangeRateService>().findBetween(null, null).map { it.date.toString() }

    @Test
    fun `one request for a working day, and none again until the next one is published`() {
        // 16:15 in Frankfurt is 14:15 UTC in the summer, and 15:15 in the winter.
        for ((friday, monday, hour) in listOf(
            Triple("2030-06-14", "2030-06-17", 14),
            Triple("2030-11-15", "2030-11-18", 15),
        )) {
            withBank { bank, server ->
                bank.publish(friday)
                server.fetch("${friday}T$hour:20:00Z")
                assertThat(bank.requests).hasSize(1)
                bank.publish(monday)

                assertThat(server.stepUntil("${monday}T$hour:10:00Z", bank))
                    .describedAs(friday)
                    .isEmpty()
                server.fetch("${monday}T$hour:14:59Z")
                assertThat(bank.requests).hasSize(1)
                server.fetch("${monday}T$hour:15:00Z")
                assertThat(bank.requests).hasSize(2)
                assertThat(server.findDays()).containsExactly(friday, monday)
                assertThat(server.stepUntil("${monday}T23:50:00Z", bank)).isEmpty()
            }
        }
    }

    @Test
    fun `a day that isn't there is asked for again, with longer and longer between`() =
        withBank { bank, server ->
            bank.publish("2030-06-13")
            bank.lastModified = "Thu, 13 Jun 2030 14:00:00 GMT"
            val first = Instant.parse("2030-06-14T14:20:00Z")
            server.fetch(first.toString())
            assertThat(bank.requests).hasSize(1)

            val again = server.stepUntil("2030-06-16T05:30:00Z", bank)
            assertThat(again.map { Duration.between(first, it).toHours() }).containsExactly(1, 3, 7, 15, 27, 39)
            assertThat(again).allMatch { Duration.between(first, it).toMinutesPart() == 0 }
            assertThat(bank.requests.first().headers).doesNotContainKey("if-modified-since")
            assertThat(bank.requests.drop(1)).allMatch { it.headers["if-modified-since"] == bank.lastModified }

            server.stepUntil("2030-06-17T14:10:00Z", bank)
            // Monday's day is expected now: at once, and then from one hour again.
            val monday = server.stepUntil("2030-06-17T18:20:00Z", bank)
            assertThat(monday.map(Instant::toString))
                .containsExactly("2030-06-17T14:20:00Z", "2030-06-17T15:20:00Z", "2030-06-17T17:20:00Z")
        }

    @Test
    fun `when the source fails the last rates stay, and one line says so`(output: CapturedOutput) =
        withBank { bank, server ->
            bank.publish("2030-06-14")
            server.fetch()

            // Would be saved, if it was believed.
            bank.publish("2030-06-17")
            val large = bankXml(bank.days.toList()) + "<!--${" ".repeat(2 * 1024 * 1024)}-->"
            val failures =
                listOf<Pair<String, () -> Unit>>(
                    "status 500" to { bank.status = 500 },
                    "a redirect" to {
                        bank.status = 302
                        bank.location = "/elsewhere.xml"
                    },
                    "too large" to { bank.body = large },
                    "without an end" to { bank.endless = true },
                    "away" to { bank.close() },
                )
            // A day further each time, so that there is a new day to ask for.
            for ((index, failure) in failures.withIndex()) {
                val (name, fail) = failure
                bank.status = 200
                bank.location = null
                bank.body = null
                bank.endless = false
                fail()
                val logged = output.all.length
                val asked = bank.requests.size

                server.fetch("2030-06-${17 + index}T14:20:00Z")

                assertThat(bank.requests.size - asked)
                    .describedAs(name)
                    .isEqualTo(if (name == "away") 0 else 1)
                assertThat(server.findDays())
                    .describedAs(name)
                    .containsExactly("2030-06-14")
                val lines =
                    output.all
                        .substring(logged)
                        .lines()
                        .filter { "exchange rate" in it.lowercase() }
                assertThat(lines).describedAs(name).hasSize(1)
                assertThat(lines.single())
                    .contains("WARN")
                    .contains("The last ones are from 2030-06-14")
            }
            assertThat(server.signedIn("reader").get("/rates")["day"].asString()).isEqualTo("2030-06-14")
        }

    @Test
    fun `days that were missed are filled in from the same file`() =
        withBank { bank, server ->
            bank.publish("2030-06-14")
            server.fetch()
            val missed = listOf("17", "18", "19", "20", "21", "24", "25", "26").map { "2030-06-$it" }
            bank.publish(*missed.toTypedArray())

            server.fetch("2030-06-26T14:20:00Z")

            assertThat(bank.requests).hasSize(2)
            assertThat(server.findDays()).containsExactlyElementsOf(listOf("2030-06-14") + missed)
        }

    @Test
    fun `the request says nothing about the server or its users`() =
        withBank { bank, server ->
            server.signedIn("anna")
            bank.publish("2030-06-14")
            bank.lastModified = "Fri, 14 Jun 2030 14:00:00 GMT"
            server.fetch()
            server.fetch("2030-06-17T14:20:00Z")

            assertThat(bank.requests).hasSize(2)
            val usual =
                setOf(
                    "host",
                    "user-agent",
                    "accept",
                    "connection",
                    "upgrade",
                    "http2-settings",
                    "content-length",
                    "if-modified-since",
                )
            for (request in bank.requests) {
                assertThat(request.method).isEqualTo("GET")
                assertThat(request.path).isEqualTo("/eurofxref.xml")
                assertThat(request.query).isNull()
                assertThat(request.body).isEmpty()
                assertThat(request.headers.keys).isSubsetOf(usual)
                val headers =
                    request.headers.values
                        .joinToString()
                        .lowercase()
                assertThat(headers).doesNotContain("anna", "keeper", "kortopia")
            }
        }
}
