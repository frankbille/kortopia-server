package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.gradedPrice
import dk.frankbille.kortopia.server.fixture.gradedPrices
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.graded
import dk.frankbille.kortopia.server.portfolio.pebblit
import dk.frankbille.kortopia.server.portfolio.remove
import dk.frankbille.kortopia.server.portfolio.withCards
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.queryForObject

/** `GET /ingest/graded-cards`. */
class GradedCardControllerTest {

    private val server = Server.shared

    private lateinit var sync: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.withCards()
    }

    private fun lines() =
        sync.get("/ingest/graded-cards").let { answer ->
            assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
            answer.lines.map { line -> line.properties().associate { it.key to it.value.asString() } }
        }

    private fun line(
        number: Int,
        company: String = "psa",
        grade: String = "9",
        version: String = "normal",
    ) = mapOf("card" to "en/moss-$number", "version" to version, "company" to company, "grade" to grade)

    @Test
    fun `each card, version, company and grade once, and nothing about who`() {
        val anna = Phone(server.signedIn("anna"))
        val bert = Phone(server.signedIn("bert"))
        anna.sync(
            add(card = pebblit(2), grading = graded(number = "12345678")),
            add(card = pebblit(1), grading = graded("psa", "10")),
            add(card = pebblit(1), grading = graded("cgc", "9")),
            add(card = pebblit(1), version = "reverse", grading = graded()),
        )
        bert.sync(add(card = pebblit(2), grading = graded(number = "87654321")))

        assertThat(lines()).containsExactly(
            line(1, "cgc"),
            line(1, grade = "10"),
            line(1, version = "reverse"),
            line(2),
        )
    }

    @Test
    fun `a removed copy leaves the list, and its price stays stored`() {
        val anna = Phone(server.signedIn("anna"))
        val copy = add(card = pebblit(1), grading = graded())
        anna.sync(copy)
        sync.gradedPrices("2030-06-15", gradedPrice("en/moss-1", 100))
        assertThat(lines()).containsExactly(line(1))

        anna.sync(remove(copy.copyId))

        assertThat(lines()).isEmpty()
        assertThat(server.jdbcTemplate.queryForObject<Long>("SELECT COUNT(*) FROM graded_price_series")).isEqualTo(1)
    }

    @Test
    fun `not ungraded copies, unknown cards or removed cards`() {
        val unknown = pebblit(1) + ("id" to "en/nowhere-1")
        Phone(server.signedIn("anna")).sync(
            add(card = pebblit(1)),
            add(card = pebblit(2), grading = graded()),
            add(card = unknown, grading = graded()),
        )
        sync.cards(removed("en/moss-2"))

        assertThat(lines()).isEmpty()
    }

    @Test
    fun `only a key for delivering may ask`() {
        assertThat(server.anonymous().get("/ingest/graded-cards").status).isEqualTo(401)
        assertThat(server.signedIn("anna").get("/ingest/graded-cards").status).isEqualTo(403)
        assertThat(server.admin().get("/ingest/graded-cards").status).isEqualTo(403)
    }
}
