package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.catalog.card
import dk.frankbille.kortopia.server.catalog.cards
import dk.frankbille.kortopia.server.catalog.images
import dk.frankbille.kortopia.server.catalog.picture
import dk.frankbille.kortopia.server.catalog.price
import dk.frankbille.kortopia.server.catalog.prices
import dk.frankbille.kortopia.server.catalog.removed
import dk.frankbille.kortopia.server.catalog.set
import dk.frankbille.kortopia.server.catalog.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class CardPagesTest {
    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    /** Three sets in two series and another language, with something missing of everything. */
    private fun library() {
        sync.sets(
            set("en/moss1", "name" to "Moss Hollow", "series" to "Old Moss", "code" to "MOS", "releaseDate" to "2020-02-01", "official" to 4),
            set("en/moss2", "name" to "Moss Return", "series" to "Old Moss", "releaseDate" to "2021-02-01", "official" to 2),
            set("en/fern1", "name" to "Fern Valley", "releaseDate" to "2022-02-01"),
            set("ja/koke1", "name" to "苔の谷", "names" to mapOf("en" to "Moss Valley"), "releaseDate" to "2019-02-01", "official" to 3),
        )
        sync.cards(
            card("en/moss1-001", more = arrayOf("name" to "Pebblit", "versions" to listOf("normal", "reverse"), "position" to 1)),
            card("en/moss1-002", more = arrayOf("name" to "Flabébel", "position" to 2)),
            card("en/moss1-004", more = arrayOf("name" to "Pebblit ex", "printed" to "004/004", "position" to 4)),
            card("en/moss1-005", more = arrayOf("name" to "Gravelit", "position" to 5)),
            card("en/moss2-1"), card("en/moss2-2"),
            card("ja/koke1-001", more = arrayOf("name" to "ガラリ", "names" to mapOf("en" to "Garari"))),
        )
        sync.images("large:en/moss1-001" to picture(300, 420), "large:en/moss1-002" to picture(300, 420), "large:en/moss2-1" to picture(300, 420))
        sync.prices("2030-06-14", price("en/moss1-001", 123_456, low = 20), price("en/moss1-001", null, "reverse", low = 5), price("en/moss1-002", 300))
    }

    @Test
    fun `every page can be shown`() {
        library()
        sync.cards(removed("en/moss2-2"))
        val browser = Backoffice.signedIn()
        for (path in listOf(
            "/cards", "/cards?q=pebblit", "/cards?q=nothing+like+it", "/cards/en", "/cards/en?series=Old+Moss", "/cards/en?series=", "/cards/en/set/moss1", "/cards/en/set/fern1",
            "/cards/en/set/moss1?show=no-price", "/cards/en/card/moss1-001", "/cards/en/card/moss1-005", "/cards/en/card/moss2-2", "/cards/ja/card/koke1-001",
            "/missing", "/missing/pictures", "/missing/prices", "/missing/pictures?show=sets", "/missing/prices?show=all", "/missing/sets", "/missing/removed",
        )) {
            val page = browser.get("/backoffice$path")
            println("=== $path ${page.status}\n${page.text}\n")
            assertThat(page.status).describedAs(path).isEqualTo(200)
        }
        println(browser.get("/backoffice/missing/prices/csv?show=all").html)
    }
}
