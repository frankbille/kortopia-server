package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.Answer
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

    /** The card as it is delivered, with [more] put over the usual fields. */
    private fun deliverCard(vararg more: Pair<String, Any?>): Answer {
        sync.sets(set("en/moss1", "name" to "Moss Hollow", "official" to 98))
        return sync.cards(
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
                        *more,
                    ),
            ),
        )
    }

    private fun cardAddress() = "/backoffice/cards/en/card/moss1-001"

    private fun saveAddress() = "${cardAddress()}/corrections"

    private fun takeBackAddress() = "${saveAddress()}/take-back"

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

    /** The number of the last change in the feed of the cards. */
    private fun feedRevision(): Long =
        server.jdbcTemplate.queryForObject("SELECT rev FROM feed WHERE name = 'cards'", Long::class.java)!!

    private fun cursorOf(user: Client): String =
        user
            .get("/changes/cards")
            .json
            .get("cursor")
            .asString()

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

            val again = deliverCard()
            assertThat(again.counts()).containsExactly(0, 0, 1, 0)

            val page = browser.get(cardAddress())
            assertThat(page.text).contains("Pebblit II").contains("Rare")
        }

        @Test
        fun `a delivery that changes the card keeps the correction, and the page says the source says something new`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val browser = browser()
            browser.save("name" to "Pebblit II")

            deliverCard(
                "name" to "Pebblit III",
                "printed" to "2/98",
                "rarity" to "Uncommon",
                "versions" to listOf("normal", "reverse"),
            )

            val card = phoneCard(anna)
            assertThat(card).contains("Pebblit II").contains("Uncommon").contains("reverse")
            // The source says something new since the correction was made: the page says so, with both values.
            val page = browser.get(cardAddress())
            assertThat(page.text)
                .contains("The source says: Pebblit III")
                .contains("The source said 'Pebblit' when this was corrected, and says 'Pebblit III' now.")
            // The program that delivers still gets what was delivered, without the correction.
            val ingest = sync.get("/ingest/cards")
            assertThat(ingest.text).contains("\"name\":\"Pebblit III\"").doesNotContain("\"name\":\"Pebblit II\"")
        }

        @Test
        fun `saving again keeps the correction and takes the source's present value as the new starting point`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val browser = browser()
            browser.save("name" to "Pebblit II")
            deliverCard("name" to "Pebblit III")
            val cursor = cursorOf(anna)
            assertThat(browser.get(cardAddress()).text).contains("The source said 'Pebblit' when this was corrected")
            val before = feedRevision()

            // The administrator saves the form again without changing a value: keep the correction.
            val answer = browser.save()

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(answer.location).isEqualTo("${cardAddress()}?done=corrections-kept")
            // The card the phones get is as it was: no new number, and the phone hears of nothing.
            assertThat(feedRevision()).isEqualTo(before)
            val heard = anna.get("/changes/cards?cursor=$cursor").json
            assertThat(heard.get("cards").size()).isZero()
            assertThat(heard.get("removedCards").size()).isZero()
            // The notice is gone, and the correction is still there, with the source's present value.
            val page = browser.get(cardAddress())
            assertThat(page.text)
                .contains("Pebblit II")
                .contains("The source says: Pebblit III")
                .doesNotContain("The source said")
        }

        @Test
        fun `a save keeps the notice for a source change the administrator has not seen`() {
            deliverCard()
            val browser = browser()
            browser.save("rarity" to "Rare")
            // The page is opened while the source still says Common, and the form is filled in from it.
            val form = browser.get(cardAddress()).form(saveAddress()).toMutableMap()
            form["illustrator"] = "Anna Moss"
            // The source moves on while the page is open.
            deliverCard("rarity" to "Ultra")

            val answer = browser.post(saveAddress(), form)

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            // The starting point is what the page showed, so the change is still noticed, with both values.
            assertThat(browser.get(cardAddress()).text)
                .contains("Anna Moss")
                .contains("The source said 'Common' when this was corrected, and says 'Ultra' now.")
            assertThat(browser.get("/backoffice/corrections?show=source-changed").text).contains("Rarity")
            // Saving the page as it is shown now keeps the correction and removes the notice.
            val kept = browser.save()
            assertThat(kept.location).isEqualTo("${cardAddress()}?done=corrections-kept")
            assertThat(browser.get(cardAddress()).text).doesNotContain("The source said")
        }

        @Test
        fun `a correction made from an old page keeps what the page showed as its starting point`() {
            deliverCard()
            val browser = browser()
            // The page shows the name Pebblit, and the correction is typed into that form.
            val form = browser.get(cardAddress()).form(saveAddress()).toMutableMap()
            form["name"] = "Pebblit II"
            // The source moves on while the page is open.
            deliverCard("name" to "Pebblit III")

            val answer = browser.post(saveAddress(), form)

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            // The starting point is what the page showed, so the new source value gives a notice at once.
            assertThat(browser.get(cardAddress()).text)
                .contains("The source said 'Pebblit' when this was corrected, and says 'Pebblit III' now.")
        }

        @Test
        fun `a save keeps the notice for a version change the administrator has not seen`() {
            deliverCard("versions" to listOf("normal"))
            val browser = browser()
            browser.save("addVersion" to "holo")
            // The page is opened while the source has only normal, and something else is corrected from it.
            val form = browser.get(cardAddress()).form(saveAddress()).toMutableMap()
            form["rarity"] = "Rare"
            // The source moves on while the page is open.
            deliverCard("versions" to listOf("normal", "jumbo"))

            val answer = browser.post(saveAddress(), form)

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(browser.get(cardAddress()).text)
                .contains("The source had 'normal' when this was added, and has 'normal, jumbo' now.")
        }

        @Test
        fun `taking the correction back makes the card as the source has it now`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val browser = browser()
            browser.save("name" to "Pebblit II")
            assertThat(phoneCard(anna)).contains("Pebblit II")

            // The source moves on while the correction is there.
            deliverCard("printed" to "2/98", "rarity" to "Uncommon")
            assertThat(phoneCard(anna)).contains("Pebblit II").contains("2/98").contains("Uncommon")

            val page = browser.get(cardAddress())
            val takeBack = page.form(takeBackAddress())
            val answer = browser.post(takeBackAddress(), takeBack + ("field" to "name"))

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(answer.location).isEqualTo("${cardAddress()}?done=correction-taken-back")
            val phone = phoneCard(anna)
            assertThat(phone).contains("\"name\":\"Pebblit\"").contains("2/98").doesNotContain("Pebblit II")
            assertThat(browser.get(cardAddress()).text).doesNotContain("What is corrected now")
        }

        @Test
        fun `taking back a correction the source agrees with gives no new number, and the phone hears of nothing`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val browser = browser()
            browser.save("name" to "Pebblit II")
            // The source catches up, so the correction is no longer needed.
            deliverCard("name" to "Pebblit II")
            val cursor = cursorOf(anna)
            assertThat(browser.get(cardAddress()).text).contains("no longer needed")
            val before = feedRevision()

            val page = browser.get(cardAddress())
            val answer = browser.post(takeBackAddress(), page.form(takeBackAddress()) + ("field" to "name"))

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(answer.location).isEqualTo("${cardAddress()}?done=taken-back-unchanged")
            assertThat(feedRevision()).isEqualTo(before)
            val heard = anna.get("/changes/cards?cursor=$cursor").json
            assertThat(heard.get("cards").size()).isZero()
            assertThat(heard.get("removedCards").size()).isZero()
            // The correction is gone, and the card is as the source has it.
            assertThat(browser.get(cardAddress()).text).doesNotContain("What is corrected now")
            assertThat(phoneCard(anna)).contains("\"name\":\"Pebblit II\"")
            // What was done is in the list of what administrators did.
            assertThat(browser.get("/backoffice/maintenance").text).contains("name taken back")
        }

        @Test
        fun `saving without changing anything makes no correction and sends nothing to the phones`() {
            deliverCard()
            val anna = server.signedIn("anna")
            phoneCard(anna) // the phone has the card now
            val browser = browser()
            val before = feedRevision()

            val answer = browser.save()

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(answer.location).isEqualTo("${cardAddress()}?done=nothing-changed")
            assertThat(feedRevision()).isEqualTo(before)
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
        fun `a hand-made form with text where a number belongs is a bad request, not a fault of the server`() {
            deliverCard()
            val browser = browser()
            browser.save("name" to "Pebblit II")

            val saved = browser.post(saveAddress(), browser.form().second + ("seen" to "abc"))
            assertThat(saved.status).describedAs(saved.text).isEqualTo(400)
            val page = browser.get(cardAddress())
            val takenBack = browser.post(takeBackAddress(), page.form(takeBackAddress()) + ("seen" to "abc"))
            assertThat(takenBack.status).describedAs(takenBack.text).isEqualTo(400)

            // Nothing was changed by either.
            assertThat(browser.get(cardAddress()).text).contains("Pebblit II")
        }

        @Test
        fun `a hand-made form without or with broken source values is a bad request, not a fault of the server`() {
            deliverCard()
            val browser = browser()
            val form = browser.form().second

            // A source value is missing.
            assertThat(browser.post(saveAddress(), form - "source.rarity").status).isEqualTo(400)
            // A source value breaks the limit of its field.
            assertThat(browser.post(saveAddress(), form + ("source.name" to "x".repeat(201))).status).isEqualTo(400)
            // The versions the page showed are not a JSON array of names, or break their rules.
            val brokenVersions =
                listOf(
                    "not json",
                    "\"normal\"",
                    "[\"normal\", 1]",
                    "[\"" + "x".repeat(101) + "\"]",
                    (1..101).joinToString(",", "[", "]") { "\"v$it\"" },
                )
            for (broken in brokenVersions) {
                val answer = browser.post(saveAddress(), form + ("source.versions" to broken))
                assertThat(answer.status).describedAs(broken).isEqualTo(400)
            }
            // Nothing was saved by any of them.
            assertThat(browser.get(cardAddress()).text).doesNotContain("What is corrected now")
        }

        @Test
        fun `saving to keep the corrections is in the list of what administrators did`() {
            deliverCard()
            val browser = browser()
            browser.save("name" to "Pebblit II")
            deliverCard("name" to "Pebblit III")
            val before =
                server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM administrator_action", Long::class.java)

            // The page shows the notice, and saving it as shown keeps the correction.
            val answer = browser.save()

            assertThat(answer.location).isEqualTo("${cardAddress()}?done=corrections-kept")
            val after =
                server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM administrator_action", Long::class.java)
            assertThat(after).isEqualTo(before!! + 1)
            assertThat(browser.get("/backoffice/maintenance").text).contains("en/moss1-001: name")
        }

        @Test
        fun `the notice for an added version fires when the versions change, not when only their order does`() {
            deliverCard("versions" to listOf("normal", "reverse"))
            val browser = browser()
            browser.save("addVersion" to "holo")

            // The same versions in another order: no notice.
            deliverCard("versions" to listOf("reverse", "normal"))
            assertThat(browser.get(cardAddress()).text).doesNotContain("The source had")
            // One more from the source: a notice, with both lists.
            deliverCard("versions" to listOf("normal", "reverse", "jumbo"))
            assertThat(browser.get(cardAddress()).text)
                .contains("The source had 'normal, reverse' when this was added, and has 'normal, reverse, jumbo' now.")
            // One dropped: a notice too.
            deliverCard("versions" to listOf("normal"))
            assertThat(browser.get(cardAddress()).text)
                .contains("The source had 'normal, reverse' when this was added, and has 'normal' now.")
            // The source has the added version itself: no longer needed, and not a source change.
            deliverCard("versions" to listOf("normal", "holo"))
            val text = browser.get(cardAddress()).text
            assertThat(text).contains("The source has it now, so this addition is no longer needed.")
            assertThat(text).doesNotContain("The source had")
        }

        @Test
        fun `the page says how to remove the notice, only when there is one`() {
            deliverCard()
            val browser = browser()
            val sentence = "Saving the corrections keeps them and removes the notice."
            assertThat(browser.get(cardAddress()).text).doesNotContain(sentence)
            browser.save("name" to "Pebblit II")
            assertThat(browser.get(cardAddress()).text).doesNotContain(sentence)
            deliverCard("name" to "Pebblit III")
            assertThat(browser.get(cardAddress()).text).contains(sentence)
            // A removed card has no form to save, so the sentence is not shown.
            sync.cards(removed("en/moss1-001"))
            assertThat(browser.get(cardAddress()).text).doesNotContain(sentence)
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
        fun `a removed card keeps its corrections, but cannot be corrected`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val browser = browser()
            browser.save("name" to "Pebblit II")
            // Forms opened while the card was still there.
            val staleSave = browser.form("name" to "Pebblit III").second
            val staleTakeBack = browser.get(cardAddress()).form(takeBackAddress()) + ("field" to "name")

            sync.cards(removed("en/moss1-001"))
            val cursor = cursorOf(anna)
            val removedPage = browser.get(cardAddress())
            val removedOn = removedPage.text.substringAfter("was removed on ").take(30)

            // The page still shows the corrections, says why there is no form, and has none.
            assertThat(removedPage.text)
                .contains("What is corrected now")
                .contains("Pebblit II")
                .contains("This card was removed, so its corrections can't be changed here")
            assertThat(removedPage.html).doesNotContain("Save corrections").doesNotContain("Take back")

            // A posted form is refused politely, and changes nothing.
            val saved = browser.post(saveAddress(), staleSave)
            assertThat(saved.status).describedAs(saved.text).isEqualTo(400)
            assertThat(saved.text).contains("This card was removed")
            val takenBack = browser.post(takeBackAddress(), staleTakeBack)
            assertThat(takenBack.status).describedAs(takenBack.text).isEqualTo(400)
            assertThat(takenBack.text).contains("This card was removed")

            // The removal date is as it was, and the phone does not hear of the removal again.
            assertThat(
                browser
                    .get(cardAddress())
                    .text
                    .substringAfter("was removed on ")
                    .take(30),
            ).isEqualTo(removedOn)
            val heard = anna.get("/changes/cards?cursor=$cursor").json
            assertThat(heard.get("cards").size()).isZero()
            assertThat(heard.get("removedCards").size()).isZero()

            // Delivered again, the corrections hold, and the form is there again.
            deliverCard()
            val back = browser.get(cardAddress())
            assertThat(back.text).contains("Pebblit II").contains("Save corrections")
        }

        @Test
        fun `a card that is removed and comes back keeps its corrections`() {
            deliverCard()
            val browser = browser()
            browser.save("name" to "Pebblit II")

            sync.cards(removed("en/moss1-001"))
            deliverCard()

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
            val form = page.form(takeBackAddress())
            val answer =
                browser.post(
                    takeBackAddress(),
                    form + ("field" to "versions") + ("version" to "holo"),
                )
            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(phoneCard(anna)).doesNotContain("holo").contains("normal")
        }

        @Test
        fun `what was done is in the list of administrators, and the corrected cards list finds the needless ones`() {
            deliverCard()
            val browser = browser()
            browser.save("name" to "Pebblit II", "rarity" to "Rare")

            val maintenance = browser.get("/backoffice/maintenance")
            assertThat(maintenance.text).contains("Corrected the card").contains("mira").contains("en/moss1-001")

            val list = browser.get("/backoffice/corrections")
            assertThat(list.text).contains("Pebblit II").contains("Name, Rarity")
            assertThat(list.text).doesNotContain("No longer needed:").doesNotContain("The source changed:")

            // The source catches up with the name only: the card is found under no longer needed, with which one.
            deliverCard("name" to "Pebblit II")
            val caughtUp = browser.get("/backoffice/corrections")
            assertThat(caughtUp.text).contains("No longer needed: Name")
            val onlyNeedless = browser.get("/backoffice/corrections?show=unneeded")
            assertThat(onlyNeedless.text).contains("Pebblit II").contains("No longer needed: Name")

            // The source says something new about the rarity: the list shows it, and can find the card.
            deliverCard("name" to "Pebblit II", "rarity" to "Ultra rare")
            val changed = browser.get("/backoffice/corrections")
            assertThat(changed.text)
                .contains("No longer needed: Name")
                .contains("The source changed: Rarity")
            val onlyChanged = browser.get("/backoffice/corrections?show=source-changed")
            assertThat(onlyChanged.text).contains("Pebblit II").contains("The source changed: Rarity")
            // The card's page says both, with the values.
            assertThat(browser.get(cardAddress()).text)
                .contains("The source says the same now, so this correction is no longer needed.")
                .contains("The source said 'Common' when this was corrected, and says 'Ultra rare' now.")
        }

        @Test
        fun `a phone that missed a correction while an older image ran gets it by fetching everything again`() {
            deliverCard()
            val anna = server.signedIn("anna")
            val cursor = cursorOf(anna) // the phone has the card as delivered, and a cursor past its number
            // What going back to an older image leaves: a correction the card's number doesn't tell about.
            // The older image ignores card_correction, so a phone that synced while it ran has what was
            // delivered. Written here as that leaves the database.
            server.jdbcTemplate.update(
                "INSERT INTO card_correction (card_id, fields, rev, updated_at) VALUES ('en/moss1-001', ?, 0, 0)",
                """{"name":{"value":"Pebblit II","who":"mira","at":1,"source":"Pebblit"}}""",
            )

            // The phone hears of nothing: the card's number hasn't moved past its cursor.
            val quiet = anna.get("/changes/cards?cursor=$cursor").json
            assertThat(quiet.get("cards").size()).isZero()

            // Fetch again on the maintenance page: every cursor expires, and beginning again gives the corrected card.
            val browser = browser()
            val ask = browser.get("/backoffice/maintenance/fetch-again")
            val answer =
                browser.post(
                    "/backoffice/maintenance/fetch-again",
                    ask.form("/backoffice/maintenance/fetch-again"),
                )
            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)

            assertThat(anna.get("/changes/cards?cursor=$cursor").status).isEqualTo(410)
            assertThat(phoneCard(anna)).contains("Pebblit II")
        }
    }
}
