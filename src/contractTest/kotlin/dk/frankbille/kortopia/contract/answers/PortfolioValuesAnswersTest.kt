package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import dk.frankbille.kortopia.contract.world.ValuedPortfolio
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode

/** What the portfolio was worth on each day. The tests only read, apart from the cursors they end. */
class PortfolioValuesAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        ValuedPortfolio.deliver(server)
        phone = server.newUser("asrun")
        kept.callUser(phone.get("/me").text("id"), "Asrun")
        ValuedPortfolio.fill(server, phone)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Days {

        @Test
        fun `all days come the first time`() {
            kept.compare("portfolio/values", phone.get("/portfolio/values"))
        }

        @Test
        fun `nothing comes when nothing is new`() {
            val cursor = phone.get("/portfolio/values").text("cursor")

            kept.compare("portfolio/values-nothing-new", phone.get("/portfolio/values?cursor=$cursor"))
        }

        @Test
        fun `they come in pages`() {
            val first = phone.get("/portfolio/values?limit=2")
            val second = phone.get("/portfolio/values?limit=2&cursor=${first.text("cursor")}")
            val third = phone.get("/portfolio/values?limit=2&cursor=${second.text("cursor")}")

            kept.compare("portfolio/values-first-page", first)
            kept.compare("portfolio/values-second-page", second)
            kept.compare("portfolio/values-last-page", third)
        }

        @Test
        fun `a user without copies has no days`() {
            val other = server.newUser("bera")
            kept.callUser(other.get("/me").text("id"), "Bera")

            kept.compare("portfolio/values-none", other.get("/portfolio/values"))
        }
    }

    /**
     * Worked out by hand from docs/API.md. A day is the portfolio as it was when it ended, with that day's prices,
     * or the last from before. `fromPrices` is what the same cards went up or down, and `fromCards` the rest.
     */
    @Nested
    inner class WorkedOutByHand {

        /**
         * The 10th had copies 1, 5 and 7 at 125 each and copy 4 without a price: 375. The 11th has them at 150,
         * and copy 2 (310) and copy 3 (5, added late on the 10th by the clock in UTC) are new.
         */
        @Test
        fun `a day with prices and new copies`() {
            val day = day("2024-06-11")

            assertThat(day.get("value").asLong()).isEqualTo(765)
            assertThat(day.get("copies").asInt()).isEqualTo(6)
            assertThat(day.get("unpriced").asInt()).isEqualTo(1)
            assertThat(day.get("olderPrice").asInt()).isZero()
            assertThat(day.get("fromPrices").asLong()).isEqualTo(75)
            assertThat(day.get("fromCards").asLong()).isEqualTo(315)
        }

        /** No prices that day. Copy 5 (150) is removed, and copy 7 is now a reverse (310 instead of 150). */
        @Test
        fun `a day without prices`() {
            val day = day("2024-06-12")

            assertThat(day.get("value").asLong()).isEqualTo(775)
            assertThat(day.get("copies").asInt()).isEqualTo(5)
            assertThat(day.get("unpriced").asInt()).isEqualTo(1)
            assertThat(day.get("olderPrice").asInt()).isEqualTo(4)
            assertThat(day.get("fromPrices").asLong()).isZero()
            assertThat(day.get("fromCards").asLong()).isEqualTo(10)
        }

        /** Copy 1 goes from 150 to 145 and copy 3 stays at 5. Copies 2 and 7 are out: the reverse has no price. */
        @Test
        fun `a day where a price is gone`() {
            val day = day("2024-06-13")

            assertThat(day.get("value").asLong()).isEqualTo(150)
            assertThat(day.get("unpriced").asInt()).isEqualTo(3)
            assertThat(day.get("fromPrices").asLong()).isEqualTo(-5)
            assertThat(day.get("fromCards").asLong()).isEqualTo(-620)
        }

        private fun day(day: String): JsonNode =
            phone.get("/portfolio/values").json.get("days")
                .single { it.get("day").asString() == day && it.get("source").asString() == "cardmarket" }
    }

    @Nested
    inner class WorkedOutAgain {

        @Test
        fun `all days come to the same when they are worked out again`() {
            val before = savedDays()

            server.database.update("UPDATE portfolio_value_work SET from_day = 0, marks = marks + 1")
            // What was left to do is done when the server starts.
            server.startAgain()
            server.waitUntilWorkedOut()

            assertThat(before).isNotEmpty()
            assertThat(savedDays()).isEqualTo(before)
        }

        @Test
        fun `the days of a copy that was removed when it was added stay, with nothing`() {
            val other = server.newUser("disa")
            kept.callUser(other.get("/me").text("id"), "Disa")
            val at = PhoneChanges.JUNE_TENTH_AT_NOON
            PhoneChanges.sync(other, PhoneChanges.add(change = 1, copy = 1, at = at)).expect(200)
            server.waitUntilWorkedOut()

            PhoneChanges.sync(other, PhoneChanges.remove(change = 2, copy = 1, at = at)).expect(200)
            server.waitUntilWorkedOut()

            kept.compare("portfolio/values-only-copy-removed", other.get("/portfolio/values"))
        }

        private fun savedDays(): List<Map<String, Any?>> =
            server.database.rows("SELECT * FROM portfolio_value ORDER BY user_id, source, currency, day")
    }

    @Nested
    inner class Refused {

        @Test
        fun `the limit is at least 1`() {
            kept.compare("portfolio/values-limit-zero", phone.get("/portfolio/values?limit=0"))
        }

        @Test
        fun `the limit is at most 10000`() {
            kept.compare("portfolio/values-limit-too-high", phone.get("/portfolio/values?limit=10001"))
        }

        @Test
        fun `the cursor must be one from the server`() {
            kept.compare("portfolio/values-bad-cursor", phone.get("/portfolio/values?cursor=moss"))
        }

        @Test
        fun `an expired cursor is refused`() {
            val cursor = phone.get("/portfolio/values").text("cursor")
            server.administrator().post("/admin/expire-cursors").expect(204)

            kept.compare("portfolio/values-cursor-expired", phone.get("/portfolio/values?cursor=$cursor"))
        }
    }
}
