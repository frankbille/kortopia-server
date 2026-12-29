package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** A server that has no exchange rates. */
class NoRateAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `there are no latest rates`() {
        kept.compare("rates/no-rates", phone.get("/rates"))
    }

    @Test
    fun `the history is empty`() {
        kept.compare("rates/history-without-rates", phone.get("/rates/history"))
    }
}
