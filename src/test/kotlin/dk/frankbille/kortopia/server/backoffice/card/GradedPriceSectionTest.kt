package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.gradedPrice
import dk.frankbille.kortopia.server.fixture.gradedPrices
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TITLE = "Prices for graded copies"

/** The section of the page of a card. Today is 2030-06-15. */
class GradedPriceSectionTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        sync.sets(set("en/moss1"))
        sync.cards(
            card("en/moss1-001", more = arrayOf("versions" to listOf("normal", "reverse"))),
            card("en/moss1-002"),
        )
    }

    private fun page(id: String = "moss1-001") =
        browser.get("/backoffice/cards/en/card/$id").also { assertThat(it.status).isEqualTo(200) }

    /** The rows of the table of graded prices, without its heading. */
    private fun gradedRows(): List<List<String>> {
        val rows = page().rows
        return rows.drop(rows.indexOfFirst { "Grade" in it } + 1)
    }

    @Test
    fun `there is only a section when the card has a graded price`() {
        sync.gradedPrices("2030-06-14", gradedPrice("en/moss1-002", 100))

        assertThat(page().text).doesNotContain(TITLE, "slabsales")
        assertThat(page("moss1-002").text).contains(TITLE, "some days ago isn't old")
    }

    @Test
    fun `by version, company and grade, as on the label`() {
        sync.gradedPrices(
            "2030-06-14",
            gradedPrice("en/moss1-001", 100, company = "cgc", grade = "pristine-10"),
            gradedPrice("en/moss1-001", 200, company = "cgc", grade = "9"),
            gradedPrice("en/moss1-001", 300, grade = "9", low = 250),
            gradedPrice("en/moss1-001", 400, grade = "10"),
            gradedPrice("en/moss1-001", 500, version = "reverse"),
        )

        assertThat(gradedRows().map { it.take(2) }).containsExactly(
            listOf("normal slabsales", "PSA 10"),
            listOf("normal slabsales", "PSA 9"),
            listOf("normal slabsales", "CGC Pristine 10"),
            listOf("normal slabsales", "CGC 9"),
            listOf("reverse slabsales", "PSA 9"),
        )
        assertThat(gradedRows()[1])
            .containsExactly("normal slabsales", "PSA 9", "3.00 USD", "2.50 USD", "14 June 2030")
    }

    @Test
    fun `codes that aren't known are shown as they are, and come last`() {
        sync.gradedPrices(
            "2030-06-14",
            gradedPrice("en/moss1-001", 100),
            gradedPrice("en/moss1-001", 200, grade = "10"),
        )
        // As after going back to an older version.
        server.jdbcTemplate.update("UPDATE graded_price_series SET company = 'zzz', grade = '11' WHERE grade = '10'")

        assertThat(gradedRows().map { it[1] }).containsExactly("PSA 9", "zzz 11")
    }

    @Test
    fun `a price that is taken away is said to be gone, and an old one isn't marked`() {
        sync.gradedPrices("2030-05-01", gradedPrice("en/moss1-001", 100))
        assertThat(page().text).doesNotContain("No newer price has come")

        sync.gradedPrices("2030-06-14", gradedPrice("en/moss1-001", null))

        assertThat(gradedRows().single())
            .containsExactly("normal slabsales", "PSA 9", "–", "–", "14 June 2030 The source has no price now")
    }

    @Test
    fun `the ordinary prices and charts are as before`() {
        sync.prices("2030-06-14", price("en/moss1-001", 100))
        val before = page()

        sync.gradedPrices("2030-06-15", gradedPrice("en/moss1-001", 999))

        val after = page()
        // The table of versions comes first, and everything from the linked products on comes after the new one.
        assertThat(after.rows.take(before.rows.indexOfFirst { "Day" in it } + 3))
            .isEqualTo(before.rows.take(before.rows.indexOfFirst { "Day" in it } + 3))
        assertThat(after.text.substringAfter("Linked products"))
            .isEqualTo(before.text.substringAfter("Linked products"))
    }
}
