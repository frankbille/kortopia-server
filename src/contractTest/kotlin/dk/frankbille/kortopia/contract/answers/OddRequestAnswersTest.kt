package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.ManyCards
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What the web framework answers rather than our own code, and so what another one would easily do differently. */
class OddRequestAnswersTest {

    private val server = TestServer()
    private val deliverer = server.newDeliverer()
    private val anna = server.newUser("anna")
    private val kept = KeptAnswers()

    @BeforeAll
    fun fill() {
        kept.callUser(anna.get("/me").text("id"), "Anna")
        MossHollow.deliverCards(deliverer)
        deliverer.deliver("/ingest/sets", listOf(ManyCards.set)).expect(200)
        deliverer.deliver("/ingest/cards", ManyCards.cards).expect(200)
        deliverer.deliverPictures(listOf("small:en/moss1-001" to Drawings.png(60, 100, 140))).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Bodies {

        @Test
        fun `JSON that is broken`() {
            kept.compare("odd/broken-json", lookUp("""{"ids": ["en/moss1-001" """))
        }

        @Test
        fun `nothing at all`() {
            kept.compare("odd/no-body", anna.send("POST", LOOK_UP, null, JSON))
        }

        @Test
        fun `null instead of an object`() {
            kept.compare("odd/null-body", lookUp("null"))
        }

        @Test
        fun `a list instead of an object`() {
            kept.compare("odd/list-as-body", lookUp("""["en/moss1-001"]"""))
        }

        @Test
        fun `a text instead of a list`() {
            kept.compare("odd/text-instead-of-list", lookUp("""{"ids": "en/moss1-001"}"""))
        }

        @Test
        fun `null inside a list`() {
            kept.compare("odd/null-in-list", lookUp("""{"ids": [null]}"""))
        }

        @Test
        fun `a number instead of a text`() {
            kept.compare("odd/number-instead-of-text", lookUp("""{"ids": [12]}"""))
        }

        @Test
        fun `a text instead of a number`() {
            val answer = anna.post("/portfolio/sync", """{"changes": [], "limit": "2"}""")

            kept.compare("odd/text-instead-of-number", answer)
        }

        @Test
        fun `a number with decimals instead of a whole one`() {
            val answer = anna.post("/portfolio/sync", """{"changes": [], "limit": 2.5}""")

            kept.compare("odd/decimals-instead-of-whole-number", answer)
        }

        @Test
        fun `more after the end`() {
            kept.compare("odd/more-after-the-end", lookUp("""{"ids": ["en/moss1-002"]} {"ids": []}"""))
        }

        @Test
        fun `a field that comes twice`() {
            kept.compare("odd/field-twice", lookUp("""{"ids": ["en/moss1-001"], "ids": ["en/moss1-002"]}"""))
        }

        @Test
        fun `a body that is too large`() {
            val blanks = " ".repeat(256 * 1024)

            kept.compare("odd/too-large", lookUp("""{"ids": []$blanks}"""), hasSecurityHeaders = false)
        }

        private fun lookUp(body: String): Answer =
            anna.post("/cards/lookup", body)
    }

    @Nested
    inner class Headers {

        @Test
        fun `a body that says it is a text`() {
            val answer = anna.send("POST", LOOK_UP, "{\"ids\": []}".toByteArray(), "Content-Type" to "text/plain")

            kept.compare("odd/body-of-another-type", answer)
        }

        @Test
        fun `a body that doesn't say what it is`() {
            kept.compare("odd/body-without-type", anna.send("POST", LOOK_UP, "{\"ids\": []}".toByteArray()))
        }

        @Test
        fun `somebody who only takes pages`() {
            kept.compare("odd/accept-pages", anna.get("/cards/en/moss1-002", "Accept" to "text/html"))
        }

        @Test
        fun `somebody who only takes pages, and asks for what isn't there`() {
            kept.compare("odd/accept-pages-not-found", anna.get("/cards/en/nothing", "Accept" to "text/html"))
        }

        @Test
        fun `a page of another site gets no permission to read`() {
            kept.compare("odd/other-site", anna.get("/cards/en/moss1-002", "Origin" to "https://other.example.org"))
        }

        @Test
        fun `a key that isn't sent as a bearer`() {
            val client = server.anonymous().with("Authorization", "Basic a2VlcGVyOnNlY3JldA==")

            kept.compare("odd/basic-authorization", client.get("/me"))
        }

        @Test
        fun `a bearer in small letters`() {
            val client = server.anonymous().with("Authorization", "bearer ${anna.key}")

            kept.compare("odd/bearer-in-small-letters", client.get("/sets/en/fern1"))
        }

        @Test
        fun `a key in the address isn't one`() {
            val answer = server.anonymous().get("/sets/en/fern1?access_token=abc")

            kept.compare("odd/key-in-address", answer)
        }
    }

    @Nested
    inner class Addresses {

        @Test
        fun `a method that the address doesn't have`() {
            kept.compare("odd/wrong-method", anna.delete("/cards/en/moss1-001"))
        }

        @Test
        fun `only the headers`() {
            kept.compare("odd/head", anna.send("HEAD", "/api/v1/cards/en/moss1-001"))
        }

        @Test
        fun `a slash that is written as a code`() {
            // The web server itself says no, with a page of its own.
            assertThat(anna.get("/cards/en%2Fmoss1-001").status).isEqualTo(400)
        }

        @Test
        fun `two slashes`() {
            kept.compare("odd/two-slashes", anna.get("//cards/en/moss1-001"), hasSecurityHeaders = false)
        }

        @Test
        fun `a semicolon`() {
            kept.compare("odd/semicolon", anna.get("/cards/en/moss1-001;a=b"), hasSecurityHeaders = false)
        }

        @Test
        fun `a parameter that nobody knows`() {
            kept.compare("odd/unknown-parameter", anna.get("/cards/en/moss1-002?something=else"))
        }
    }

    /** An app has always got them so, and a year of prices is large on a phone's connection. */
    @Nested
    inner class Compressed {

        @Test
        fun `a long answer is compressed for those who can read it`() {
            val plain = anna.get("/changes/cards")
            val compressed = anna.get("/changes/cards", "Accept-Encoding" to "gzip")

            assertThat(plain.header("Content-Encoding")).isNull()
            assertThat(compressed.header("Content-Encoding")).isEqualTo("gzip")
            assertThat(compressed.header("Vary")).containsIgnoringCase("accept-encoding")
            assertThat(compressed.text).isEqualTo(plain.text)
        }

        @Test
        fun `a long list for the program that delivers is compressed`() {
            val compressed = deliverer.get("/ingest/cards", "Accept-Encoding" to "gzip")

            assertThat(compressed.header("Content-Encoding")).isEqualTo("gzip")
        }

        @Test
        fun `a picture isn't`() {
            val picture = anna.get("/images/en/moss1-001/small", "Accept-Encoding" to "gzip").expect(200)

            assertThat(picture.header("Content-Encoding")).isNull()
        }

        @Test
        fun `a compressed answer has an ETag that works`() {
            val compressed = anna.get("/sets/en/many1", "Accept-Encoding" to "gzip").expect(200)
            val again = anna.get(
                "/sets/en/many1",
                "Accept-Encoding" to "gzip",
                "If-None-Match" to compressed.header("ETag")!!,
            )

            assertThat(compressed.header("Content-Encoding")).isEqualTo("gzip")
            assertThat(again.status).isEqualTo(304)
        }
    }

    private companion object {

        const val LOOK_UP = "/api/v1/cards/lookup"
        val JSON = "Content-Type" to "application/json"
    }
}
