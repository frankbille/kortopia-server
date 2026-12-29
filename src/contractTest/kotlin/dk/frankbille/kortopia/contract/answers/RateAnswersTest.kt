package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** Exchange rates, put in the database as the server saves them. The tests only read. */
class RateAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        save("2024-06-11", """{"DKK":7.4590,"EUR":1,"USD":1.0750}""")
        save("2024-06-10", """{"DKK":7.5,"EUR":1,"USD":1.08}""")
        save("2024-06-13", """{"DKK":7.5012,"EUR":1,"USD":1.25}""")
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun save(
        day: String,
        rates: String,
    ) {
        server.database.update(
            "INSERT INTO exchange_rate (day, rates) VALUES (?, ?)",
            LocalDate.parse(day).toEpochDay().toInt(),
            rates,
        )
    }

    @Nested
    inner class Latest {

        @Test
        fun `the rates of the newest day come`() {
            kept.compare("rates/latest", phone.get("/rates"))
        }

        @Test
        fun `the ETag comes from the day and the rates`() {
            assertThat(phone.get("/rates").header("ETag")).isEqualTo("W/\"91a399e8781489b23ec8\"")
        }

        @Test
        fun `the same rates aren't sent again`() {
            val etag = phone.get("/rates").header("ETag")!!

            kept.compare("rates/latest-not-changed", phone.get("/rates", "If-None-Match" to etag))
        }
    }

    @Nested
    inner class History {

        @Test
        fun `all days come, the oldest first`() {
            kept.compare("rates/history", phone.get("/rates/history"))
        }

        @Test
        fun `the days from a day come`() {
            kept.compare("rates/history-from", phone.get("/rates/history?from=2024-06-11"))
        }

        @Test
        fun `the days to a day come`() {
            kept.compare("rates/history-to", phone.get("/rates/history?to=2024-06-11"))
        }

        @Test
        fun `days without rates give an empty list`() {
            kept.compare("rates/history-empty", phone.get("/rates/history?from=2024-06-12&to=2024-06-12"))
        }

        @Test
        fun `the ETag comes from the days and their rates`() {
            assertThat(phone.get("/rates/history").header("ETag")).isEqualTo("W/\"f4f5a5366156a034e779\"")
        }

        @Test
        fun `the same days aren't sent again`() {
            val etag = phone.get("/rates/history").header("ETag")!!

            kept.compare("rates/history-not-changed", phone.get("/rates/history", "If-None-Match" to etag))
        }

        @Test
        fun `a day has to be a day`() {
            kept.compare("rates/history-not-a-day", phone.get("/rates/history?to=yesterday"))
        }

        @Test
        fun `the first day can't be after the last`() {
            kept.compare("rates/history-from-after-to", phone.get("/rates/history?from=2024-06-11&to=2024-06-10"))
        }
    }
}
