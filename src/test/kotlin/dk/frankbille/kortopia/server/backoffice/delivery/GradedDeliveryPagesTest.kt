package dk.frankbille.kortopia.server.backoffice.delivery

import dk.frankbille.kortopia.server.backoffice.Backoffice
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
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

/** What other pages say when there are prices for graded cards. Today is 2030-06-15. */
class GradedDeliveryPagesTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        sync.sets(set("en/moss1"))
        sync.cards(*(1..10).map { card("en/moss1-$it") }.toTypedArray())
    }

    private fun page(address: String) =
        browser.get("/backoffice$address").also { assertThat(it.status).describedAs(address).isEqualTo(200) }

    @Test
    fun `a delivery of graded prices has its name`() {
        // So that it is the newest, and the first in the list.
        server.clock.forward(Duration.ofMinutes(1))
        sync.gradedPrices("2030-06-14", gradedPrice("en/moss1-1", 100))

        val list = page("/deliveries")
        assertThat(list.text).contains("Prices for graded cards").doesNotContain("Pictures by")
        val one = list.links.first { it.startsWith("/backoffice/deliveries/") }
        assertThat(browser.get(one).text).contains("Prices for graded cards")
    }

    @Test
    fun `graded prices neither count as prices on the overview nor hide that those are old`() {
        sync.prices("2030-06-01", price("en/moss1-1", 100))
        val before = page("").text

        sync.gradedPrices("2030-06-15", gradedPrice("en/moss1-1", 100))

        val after = page("").text
        assertThat(after).contains("No new prices from cardmarket (EUR) for 14 days").doesNotContain("slabsales")
        assertThat(after.substringAfter("What is here").substringBefore("The server"))
            .isEqualTo(before.substringAfter("What is here").substringBefore("The server"))
    }

    @Test
    fun `the page of a user says that graded cards count as ungraded there`() {
        val phone = Phone(server.signedIn("anna"))
        phone.sync(
            *(1..10)
                .map {
                    add(
                        card =
                            mapOf(
                                "id" to "en/moss1-$it",
                                "name" to "Pebblit",
                                "number" to "$it",
                                "setID" to "moss1",
                                "setName" to "Moss Hollow",
                                "versions" to listOf("normal"),
                            ),
                    )
                }.toTypedArray(),
        )
        val id =
            server.jdbcTemplate.queryForObject(
                "SELECT id FROM app_user WHERE username = 'anna'",
                String::class.java,
            )

        assertThat(page("/users/$id").text)
            .contains("Graded cards count with the price of a card that isn't graded.")
    }
}
