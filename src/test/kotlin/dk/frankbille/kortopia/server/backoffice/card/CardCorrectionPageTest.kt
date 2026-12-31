package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The corrections of a single card, made on its page in the backoffice. */
class CardCorrectionPageTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun browser() = Backoffice.signedIn()

    private fun deliverCard() {
        sync.sets(set("en/moss1", "name" to "Moss Hollow", "official" to 98))
        sync.cards(
            card(
                "en/moss1-001",
                more =
                    arrayOf(
                        "name" to "Pebblit",
                        "number" to "001",
                        "printed" to "1/98",
                        "versions" to listOf("normal"),
                        "rarity" to "Common",
                        "position" to 1,
                    ),
            ),
        )
    }

    private fun cardAddress() = "/backoffice/cards/en/card/moss1-001"

    private fun saveAddress() = "${cardAddress()}/corrections"

    /** The form on the card page, with the fields as the page has them, changed by [change]. */
    private fun Browser.form(vararg change: Pair<String, String>): Pair<Page, Map<String, String>> {
        val page = get(cardAddress())
        assertThat(page.status).describedAs(page.text).isEqualTo(200)
        val form = page.form(saveAddress()).toMutableMap()
        form.putAll(change)
        return page to form
    }

    private fun Browser.save(vararg change: Pair<String, String>) = post(saveAddress(), form(*change).second)

    /** What a phone gets for the card, through /changes/cards. */
    private fun phoneCard(user: Client): String {
        val answer = user.get("/changes/cards")
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        val cards = answer.json.get("cards")
        return cards.values().first { it.get("id").asString() == "en/moss1-001" }.toString()
    }

    @Nested
    inner class Correcting {

        @Test
        fun `a corrected name reaches the phone, the search and the page, and ingest keeps what was delivered`() {
            deliverCard()
            val anna = server.signedIn("anna")
            assertThat(phoneCard(anna)).contains("Pebblit")
            val browser = browser()

            val answer = browser.save("name" to "Pebblit II")

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(answer.location).isEqualTo("${cardAddress()}?done=card-corrected")
            // The phone hears of it at its next sync, like any other change to a card.
            assertThat(phoneCard(anna)).contains("Pebblit II")
            // The other ways the app reads cards give the corrected value too.
            assertThat(anna.get("/cards/en/moss1-001").text).contains("Pebblit II")
            assertThat(anna.get("/sets/en/moss1").text).contains("Pebblit II")
            assertThat(anna.post("/cards/lookup", mapOf("ids" to listOf("en/moss1-001"))).text).contains("Pebblit II")
            // The search finds the card by its new name.
            val found = browser.get("/backoffice/cards?q=Pebblit+II")
            assertThat(found.text).contains("Pebblit II")
            // The page shows the correction and what the source says.
            val page = browser.get(answer.location!!)
            assertThat(page.text)
                .contains("What is corrected now")
                .contains("Pebblit II")
                .contains("The source says: Pebblit")
                .contains("mira")
            // The program that delivers gets what was delivered, without the correction.
            val ingest = sync.get("/ingest/cards")
            assertThat(ingest.status).isEqualTo(200)
            assertThat(ingest.text).contains("\"name\":\"Pebblit\"").doesNotContain("Pebblit II")
        }

        @Test
        fun `the same cards delivered again are unchanged, and the correction lasts`() {
            deliverCard()
            val browser = browser()
            browser.save("name" to "Pebblit II", "rarity" to "Rare")

            val again =
                sync.cards(
                    card(
                        "en/moss1-001",
                        more =
                            arrayOf(
                                "name" to "Pebblit",
                                "number" to "001",
                                "printed" to "1/98",
                                "versions" to listOf("normal"),
                                "rarity" to "Common",
                                "position" to 1,
                            ),
                    ),
                )
            assertThat(again.counts()).containsExactly(0, 0, 1, 0)

            val page = browser.get(cardAddress())
            assertThat(page.text).contains("Pebblit II").contains("Rare")
        }

        @Test
        fun `a delivery that changes the card keeps the correction and follows it in the other fields`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val browser = browser()
            browser.save("name" to "Pebblit II")

            sync.cards(
                card(
                    "en/moss1-001",
                    more =
                        arrayOf(
                            "name" to "Pebblit",
                            "number" to "001",
                            "printed" to "1/98",
                            "versions" to listOf("normal", "reverse"),
                            "rarity" to "Uncommon",
                            "position" to 1,
                        ),
                ),
            )

            val card = phoneCard(anna)
            assertThat(card).contains("Pebblit II").contains("Uncommon").contains("reverse")
            // The source says something new after the correction: the page shows it.
            val page = browser.get(cardAddress())
            assertThat(page.text).contains("The source says: Pebblit").doesNotContain("The source says: Pebblit II")
            // The program that delivers still gets what was delivered, without the correction.
            val ingest = sync.get("/ingest/cards")
            assertThat(ingest.text).contains("\"name\":\"Pebblit\"").doesNotContain("Pebblit II")
        }

        @Test
        fun `taking the correction back makes the card as the source has it now`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val browser = browser()
            browser.save("name" to "Pebblit II")
            assertThat(phoneCard(anna)).contains("Pebblit II")

            // The source moves on while the correction is there.
            sync.cards(
                card(
                    "en/moss1-001",
                    more =
                        arrayOf(
                            "name" to "Pebblit",
                            "number" to "001",
                            "printed" to "2/98",
                            "versions" to listOf("normal"),
                            "rarity" to "Uncommon",
                            "position" to 1,
                        ),
                ),
            )
            assertThat(phoneCard(anna)).contains("Pebblit II").contains("2/98").contains("Uncommon")

            val page = browser.get(cardAddress())
            val takeBack = page.form("${cardAddress()}/corrections/take-back")
            val answer = browser.post("${cardAddress()}/corrections/take-back", takeBack + ("field" to "name"))

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            val phone = phoneCard(anna)
            assertThat(phone).contains("\"name\":\"Pebblit\"").contains("2/98").doesNotContain("Pebblit II")
            assertThat(browser.get(cardAddress()).text).doesNotContain("What is corrected now")
        }

        @Test
        fun `saving without changing anything makes no correction and sends nothing to the phones`() {
            deliverCard()
            val anna = server.signedIn("anna")
            phoneCard(anna) // the phone has the card now
            val browser = browser()
            val before =
                server.jdbcTemplate.queryForObject(
                    "SELECT rev FROM feed WHERE name = 'cards'",
                    Long::class.java,
                )

            val answer = browser.save()

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(answer.location).isEqualTo("${cardAddress()}?done=nothing-changed")
            val after =
                server.jdbcTemplate.queryForObject(
                    "SELECT rev FROM feed WHERE name = 'cards'",
                    Long::class.java,
                )
            assertThat(after).isEqualTo(before)
            assertThat(
                server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM card_correction", Long::class.java),
            ).isZero()
            assertThat(browser.get("/backoffice/maintenance").text).contains("Nothing yet")
        }
    }

    @Nested
    inner class CarefulPoints {

        @Test
        fun `a field can be made empty, and the rules are those of a delivery`() {
            deliverCard()
            val browser = browser()

            val emptied = browser.save("printed" to "", "rarity" to "")
            assertThat(emptied.status).describedAs(emptied.text).isEqualTo(303)
            val page = browser.get(cardAddress())
            assertThat(page.text).contains("(empty)")

            for ((field, value) in listOf("name" to "", "number" to "", "name" to "x".repeat(201))) {
                val refused = browser.save(field to value)
                assertThat(refused.status).describedAs("$field=$value").isEqualTo(400)
            }
            // Nothing was saved by the refused forms.
            assertThat(browser.get(cardAddress()).text).contains("Pebblit")
        }

        @Test
        fun `what an administrator writes is shown as text, also with script in it`() {
            deliverCard()
            val browser = browser()

            val answer = browser.save("name" to "<script>alert(1)</script>")

            assertThat(answer.status).isEqualTo(303)
            val page = browser.get(cardAddress())
            assertThat(page.html).doesNotContain("<script>alert")
            assertThat(page.text).contains("<script>alert(1)</script>")
        }

        @Test
        fun `a form without its token changes nothing, and somebody who is not an administrator gets in nowhere`() {
            deliverCard()
            val browser = browser()
            val fields = browser.form("name" to "Pebblit II").second - "_csrf"

            assertThat(browser.post(saveAddress(), fields).status).isEqualTo(403)

            val stranger = Browser(server)
            assertThat(stranger.get(cardAddress()).status).isEqualTo(303)
            assertThat(stranger.post(saveAddress(), fields).status).isIn(303, 401, 403)
            assertThat(browser.get(cardAddress()).text).doesNotContain("Pebblit II")
        }

        @Test
        fun `two administrators do not overwrite each other unseen`() {
            deliverCard()
            val first = browser()
            val second = browser()
            val stale = second.form("name" to "From second").second
            first.save("name" to "From first")

            val answer = second.post(saveAddress(), stale)

            assertThat(answer.status).describedAs(answer.text).isEqualTo(409)
            assertThat(answer.text).contains("another administrator corrected this card meanwhile")
            assertThat(answer.text).contains("From first")
            assertThat(answer.text).doesNotContain("From second")
            assertThat(first.get(cardAddress()).text).contains("From first")
        }

        @Test
        fun `a card that is removed and comes back keeps its corrections`() {
            deliverCard()
            val browser = browser()
            browser.save("name" to "Pebblit II")

            sync.cards(removed("en/moss1-001"))
            sync.cards(
                card(
                    "en/moss1-001",
                    more =
                        arrayOf(
                            "name" to "Pebblit",
                            "number" to "001",
                            "versions" to listOf("normal"),
                            "position" to 1,
                        ),
                ),
            )

            assertThat(browser.get(cardAddress()).text).contains("Pebblit II")
        }

        @Test
        fun `a version can be added and taken back, but a delivered one never removed`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val browser = browser()

            val refused = browser.save("addVersion" to "normal")
            assertThat(refused.status).isEqualTo(400)
            assertThat(refused.text).contains("there already")

            assertThat(browser.save("addVersion" to "holo").status).isEqualTo(303)
            assertThat(phoneCard(anna)).contains("holo")

            val page = browser.get(cardAddress())
            val form = page.form("${cardAddress()}/corrections/take-back")
            val answer =
                browser.post(
                    "${cardAddress()}/corrections/take-back",
                    form + ("field" to "versions") + ("version" to "holo"),
                )
            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(phoneCard(anna)).doesNotContain("holo").contains("normal")
        }

        @Test
        fun `what was done is in the list of administrators, and the corrected cards list finds the needless ones`() {
            deliverCard()
            val browser = browser()
            browser.save("name" to "Pebblit II")

            val maintenance = browser.get("/backoffice/maintenance")
            assertThat(maintenance.text).contains("Corrected the card").contains("mira").contains("en/moss1-001")

            val list = browser.get("/backoffice/corrections")
            assertThat(list.text).contains("Pebblit II").contains("Name")
            assertThat(list.text).doesNotContain("The source says the same now")

            // The source catches up: the correction is no longer needed, and easy to find.
            sync.cards(
                card(
                    "en/moss1-001",
                    more =
                        arrayOf(
                            "name" to "Pebblit II",
                            "number" to "001",
                            "printed" to "1/98",
                            "versions" to listOf("normal"),
                            "rarity" to "Common",
                            "position" to 1,
                        ),
                ),
            )
            val caughtUp = browser.get("/backoffice/corrections")
            assertThat(caughtUp.text).contains("The source says the same now")
            val onlyNeedless = browser.get("/backoffice/corrections?show=unneeded")
            assertThat(onlyNeedless.text).contains("Pebblit II")
        }
    }
}
