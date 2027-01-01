package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.cardIds
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.gradedPrice
import dk.frankbille.kortopia.server.fixture.gradedPrices
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.graded
import dk.frankbille.kortopia.server.portfolio.remove
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val LIST = "/backoffice/missing/graded"

/** The graded cards without a price. Today is 2030-06-15. */
class GradedMissingPageTest {

    private val server get() = Backoffice.server
    private val sync: Client by lazy { server.sync() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        sync.sets(set("en/moss1", "name" to "Moss Hollow"))
        sync.cards(*(1..60).map { card(id(it)) }.toTypedArray())
    }

    private fun id(number: Int) = "en/moss1-${number.toString().padStart(3, '0')}"

    private fun copy(
        number: Int,
        company: String = "psa",
        grade: String = "9",
        version: String = "normal",
        label: String? = null,
    ) = add(
        card =
            mapOf(
                "id" to id(number),
                "name" to "Pebblit",
                "number" to "$number",
                "setID" to "moss1",
                "setName" to "Moss Hollow",
                "versions" to listOf("normal", "reverse"),
            ),
        version = version,
        grading = graded(company, grade, label),
    )

    private fun phone(name: String) = Phone(server.signedIn(name))

    private fun page(address: String = LIST) =
        browser.get(address).also { assertThat(it.status).describedAs(address).isEqualTo(200) }

    private fun rows() = page().rows.drop(1)

    private fun lines(): List<String> {
        val file = page("$LIST/csv")
        assertThat(file.html).startsWith("\uFEFF").endsWith("\r\n")
        return file.html
            .removeSuffix("\r\n")
            .split("\r\n")
            .drop(1)
    }

    private fun row(
        number: Int,
        grade: String = "PSA 9",
        version: String = "normal",
    ) = listOf("${number.toString().padStart(3, '0')}", "Pebblit", "Moss Hollow English", version, grade)

    @Test
    fun `two users with the same graded card give one line, and nothing says who, how many or which slab`() {
        val anna = phone("anna")
        anna.sync(copy(1, label = "12345678"), copy(1, label = "23456789"))
        phone("bert").sync(copy(1, label = "87654321"))

        assertThat(rows()).containsExactly(row(1))
        assertThat(lines()).containsExactly("en/moss1-001,English,en/moss1,Moss Hollow,001,Pebblit,normal,PSA 9")
        for (answer in listOf(page().html, page("$LIST/csv").html)) {
            assertThat(answer).doesNotContain("anna", "bert", "12345678", "23456789", "87654321")
        }
        assertThat(page().text).contains("This page never says who has them, or how many.", "Download as CSV, 1 line")
    }

    @Test
    fun `a card leaves when a price comes, and returns when it is taken away`() {
        phone("anna").sync(copy(1), copy(2))
        assertThat(page().cardIds).containsExactly(id(1), id(2))

        sync.gradedPrices("2030-06-14", gradedPrice(id(1), null, low = 5))
        assertThat(page().cardIds).containsExactly(id(2))

        sync.gradedPrices("2030-06-15", gradedPrice(id(1), null))
        assertThat(page().cardIds).containsExactly(id(1), id(2))

        sync.gradedPrices("2030-06-15", gradedPrice(id(1), 100), source = "slabshop")
        assertThat(page().cardIds).containsExactly(id(2))
    }

    @Test
    fun `a price for another grade, company or version doesn't count, and neither does an ordinary one`() {
        phone("anna").sync(copy(1))
        sync.prices("2030-06-15", price(id(1), 10))
        sync.gradedPrices(
            "2030-06-15",
            gradedPrice(id(1), 100, grade = "10"),
            gradedPrice(id(1), 100, company = "cgc"),
            gradedPrice(id(1), 100, version = "reverse"),
        )

        assertThat(rows()).containsExactly(row(1))
    }

    @Test
    fun `by card, version, company and grade, and not by when they were added`() {
        val anna = phone("anna")
        anna.sync(copy(2))
        anna.sync(copy(1, version = "reverse"), copy(1), copy(1, "cgc", "pristine-10"))

        assertThat(rows()).containsExactly(
            row(1, "CGC Pristine 10"),
            row(1),
            row(1, version = "reverse"),
            row(2),
        )
    }

    @Test
    fun `a removed copy is not in it`() {
        val anna = phone("anna")
        val copy = copy(1)
        anna.sync(copy, copy(2))

        anna.sync(remove(copy.copyId))

        assertThat(rows()).containsExactly(row(2))
    }

    @Test
    fun `the first page of what is missing says how many there are, with a link when there are any`() {
        val first = page("/backoffice/missing")
        assertThat(first.text).contains("Graded cards without a price of their own: 0")
        assertThat(first.links).doesNotContain(LIST)
        assertThat(page().text).contains("None.").doesNotContain("Download")

        phone("anna").sync(copy(1), copy(2))

        val then = page("/backoffice/missing")
        assertThat(then.text).contains("Graded cards without a price of their own: 2")
        assertThat(then.links).contains(LIST)
    }

    @Test
    fun `a long list has pages, and the file has all of it`() {
        phone("anna").sync(*(1..60).map { copy(it) }.toTypedArray())

        val first = page()
        assertThat(first.cardIds).hasSize(50)
        val next = first.links.single { "page=2" in it }
        assertThat(page(next).cardIds).containsExactlyElementsOf((51..60).map { id(it) })
        assertThat(first.links).contains("$LIST/csv")
        assertThat(lines()).hasSize(60)
        assertThat(page("$LIST/csv").headers.firstValue("Content-Disposition").get())
            .isEqualTo("attachment; filename=\"kortopia-missing-graded-2030-06-15.csv\"")
    }
}
