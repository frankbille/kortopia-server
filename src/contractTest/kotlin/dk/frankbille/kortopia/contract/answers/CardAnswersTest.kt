package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What the app gets about sets and cards. The tests only read, so they can come in any order. */
class CardAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Changes {

        @Test
        fun `everything comes the first time`() {
            kept.compare("cards/changes-first-time", phone.get("/changes/cards"))
        }

        @Test
        fun `nothing comes when nothing is new`() {
            val cursor = phone.get("/changes/cards").text("cursor")

            kept.compare("cards/changes-nothing-new", phone.get("/changes/cards?cursor=$cursor"))
        }

        @Test
        fun `a cursor for other languages is refused`() {
            val cursor = phone.get("/changes/cards?language=en").text("cursor")

            kept.compare("cards/changes-cursor-expired", phone.get("/changes/cards?cursor=$cursor"))
        }
    }

    @Nested
    inner class Languages {

        @Test
        fun `only the language that is asked for comes`() {
            kept.compare("cards/changes-one-language", phone.get("/changes/cards?language=ja"))
        }

        @Test
        fun `two languages can be asked for`() {
            kept.compare("cards/changes-two-languages", phone.get("/changes/cards?language=ja&language=en"))
        }

        @Test
        fun `the order of the languages makes no difference to the cursor`() {
            val one = phone.get("/changes/cards?language=ja&language=en").text("cursor")
            val other = phone.get("/changes/cards?language=en&language=ja&language=en").text("cursor")

            assertThat(other).isEqualTo(one)
            phone.get("/changes/cards?language=en&language=ja&cursor=$one").expect(200)
        }
    }

    @Nested
    inner class OneByOne {

        private val pages by lazy { Pages.oneByOne(phone, "/changes/cards") }

        @Test
        fun `a page can end after a set`() {
            kept.compare("cards/changes-page-with-a-set", pages.first())
        }

        @Test
        fun `a page can end after a card`() {
            kept.compare("cards/changes-page-with-a-card", pages[3])
        }

        @Test
        fun `the last page says that there is no more`() {
            kept.compare("cards/changes-last-page", pages.last())
        }

        @Test
        fun `the cursor says where in a change the page ended`() {
            val positions = pages.map { CursorContent.of(it.text("cursor")) }.map { "${it.change} ${it.key}" }

            assertThat(positions).containsExactly(
                "1 0en/fern1",
                "1 0en/moss1",
                "1 0ja/koke1",
                "2 1en/moss1-%3F+é",
                "2 1en/moss1-001",
                "2 1en/moss1-002",
                "3 ",
            )
        }

        @Test
        fun `the pages together have everything, in the same order`() {
            val everything = phone.get("/changes/cards").json

            for (field in listOf("sets", "cards")) {
                val paged = pages.flatMap { page -> page.json.get(field).toList() }

                assertThat(paged).containsExactlyElementsOf(everything.get(field).toList())
            }
        }
    }

    @Nested
    inner class OneCard {

        @Test
        fun `it has everything that is known about it`() {
            kept.compare("cards/card", phone.get("/cards/en/moss1-001"))
        }

        @Test
        fun `its id can have odd characters`() {
            kept.compare("cards/card-odd-id", phone.get("/cards/${MossHollow.ODD_ONE_IN_AN_ADDRESS}"))
        }

        @Test
        fun `one that doesn't exist isn't found`() {
            kept.compare("cards/card-not-found", phone.get("/cards/en/moss1-999"))
        }
    }
}
