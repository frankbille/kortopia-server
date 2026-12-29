package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.TestClock
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.TreeMap

/** Everything here is made up. */
class ExchangeRateControllerTest {

    private fun withBank(
        vararg settings: String,
        test: (FakeBank, Server) -> Unit,
    ) = FakeBank().use { bank ->
        Server(
            "--kortopia.exchange-rates=true",
            "--kortopia.exchange-rates-url=${bank.url}",
            *settings,
        ).use { test(bank, it) }
    }

    private fun Server.fetch(at: String? = null) {
        if (at != null) clock.now = Instant.parse(at)
        bean<ExchangeRateScheduler>().fetchWhenExpected()
    }

    private fun Client.fetchDays(query: String = ""): List<String> {
        val answer = get("/rates/history$query")
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        return answer["days"].values().map { it.get("day").asString() }
    }

    private fun JsonNode.readRate(currency: String): BigDecimal = get(currency).decimalValue()

    @Test
    fun `a new server has no rates, and makes none up`() {
        val server = Server.shared
        server.reset()
        val user = server.signedIn("reader")

        val latest = user.get("/rates")
        assertThat(latest.status).isEqualTo(404)
        assertThat(latest["code"].asString()).isEqualTo("no_rates")
        assertThat(user.fetchDays()).isEmpty()
    }

    @Test
    fun `after a fetch the rates are there just as the source has them`() =
        withBank { bank, server ->
            bank.publish("2030-06-14", rates = USUAL + mapOf("GBP" to "0.8", "SEK" to "12.3456789"))
            server.fetch()

            val latest = server.signedIn("reader").get("/rates")
            assertThat(latest.status).describedAs(latest.text).isEqualTo(200)
            assertThat(latest["day"].asString()).isEqualTo("2030-06-14")
            assertThat(latest["base"].asString()).isEqualTo("EUR")
            assertThat(latest["source"].asString()).isEqualTo("ecb")
            assertThat(latest["rates"].readRate("EUR")).isEqualByComparingTo("1")
            assertThat(
                latest.text,
            ).contains(""""rates":{"DKK":8,"EUR":1,"GBP":0.8,"JPY":200,"SEK":12.3456789,"USD":1.25}""")
        }

    @Test
    fun `asking again gives nothing until there is a new day`() =
        withBank { bank, server ->
            bank.publish("2030-06-14")
            server.fetch()
            val user = server.signedIn("reader")

            for (path in listOf("/rates", "/rates/history")) {
                val first = user.get(path)
                assertThat(first.headers.firstValue("Cache-Control")).contains("private, no-cache")
                val again = user.get(path, "If-None-Match" to first.headers.firstValue("ETag").get())
                assertThat(again.status).describedAs(path).isEqualTo(304)
                assertThat(again.bytes).isEmpty()
            }

            val latest =
                user
                    .get("/rates")
                    .headers
                    .firstValue("ETag")
                    .get()
            val history =
                user
                    .get("/rates/history")
                    .headers
                    .firstValue("ETag")
                    .get()
            bank.publish("2030-06-17")
            server.fetch("2030-06-17T14:20:00Z")
            assertThat(user.get("/rates", "If-None-Match" to latest).status).isEqualTo(200)
            assertThat(user.get("/rates", "If-None-Match" to latest)["day"].asString()).isEqualTo("2030-06-17")
            assertThat(user.get("/rates/history", "If-None-Match" to history).status).isEqualTo(200)
        }

    @Test
    fun `the history is in order, can be cut, and has no weekend`() =
        withBank { bank, server ->
            bank.publish("2030-06-13", "2030-06-14", "2030-06-17")
            server.fetch("2030-06-17T14:20:00Z")
            val user = server.signedIn("reader")

            assertThat(user.fetchDays()).containsExactly("2030-06-13", "2030-06-14", "2030-06-17")
            assertThat(user.fetchDays("?from=2030-06-14")).containsExactly("2030-06-14", "2030-06-17")
            assertThat(user.fetchDays("?to=2030-06-14")).containsExactly("2030-06-13", "2030-06-14")
            assertThat(user.fetchDays("?from=2030-06-14&to=2030-06-14")).containsExactly("2030-06-14")
            assertThat(user.fetchDays("?from=2030-06-15&to=2030-06-16")).isEmpty()
            val history = user.get("/rates/history")
            assertThat(history["base"].asString()).isEqualTo("EUR")
            assertThat(history["source"].asString()).isEqualTo("ecb")
            assertThat(history["days"].get(0).get("rates").readRate("DKK")).isEqualByComparingTo("8")

            for (wrong in listOf("from=yesterday", "to=2030-13-01", "from=2030-6-1", "from=2030-06-17&to=2030-06-14")) {
                assertThat(user.get("/rates/history?$wrong").status)
                    .describedAs(wrong)
                    .isEqualTo(400)
            }
        }

    @Test
    fun `prices stay in the currency they came in`() =
        withBank { bank, server ->
            val sync = server.sync()
            sync.sets(set("en/moss"))
            sync.cards(card("en/moss-1"))
            sync.prices("2030-06-14", price("en/moss-1", 150))
            val user = server.signedIn("reader")
            val paths = listOf("/cards/en/moss-1/prices", "/cards/en/moss-1/prices/history", "/changes/prices")
            val before = paths.map { user.get(it).text }
            assertThat(before.first()).contains("EUR").contains("150")

            bank.publish("2030-06-14")
            server.fetch()

            assertThat(user.get("/rates").status).isEqualTo(200)
            assertThat(paths.map { user.get(it).text }).isEqualTo(before)
        }

    @Test
    fun `turned off it asks nothing, and still gives what it has`() =
        FakeBank().use { bank ->
            bank.publish("2030-06-14")
            Server("--kortopia.exchange-rates=false", "--kortopia.exchange-rates-url=${bank.url}").use { server ->
                server.fetch()
                val user = server.signedIn("reader")
                assertThat(user.get("/rates").status).isEqualTo(404)

                server.bean<ExchangeRateService>().save(
                    listOf(
                        DailyRates(
                            LocalDate.parse("2030-06-13"),
                            TreeMap(
                                mapOf("DKK" to BigDecimal("8"), "EUR" to BigDecimal.ONE, "USD" to BigDecimal("1.25")),
                            ),
                        ),
                    ),
                )
                server.clock.now = TestClock.START.plusSeconds(30 * 86_400)
                server.fetch()

                assertThat(user.get("/rates")["day"].asString()).isEqualTo("2030-06-13")
                assertThat(bank.requests).isEmpty()
            }
        }
}
