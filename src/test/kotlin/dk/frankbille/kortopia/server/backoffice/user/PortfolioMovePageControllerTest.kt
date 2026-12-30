package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.remove
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The pages of the backoffice that move a portfolio to another user. */
class PortfolioMovePageControllerTest {

    private val server get() = Backoffice.server

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun Client.id() = get("/me")["id"].asString()

    private fun ask(
        from: String,
        to: String,
    ) = "/backoffice/users/$from/move?to=$to"

    private fun action(from: String) = "/backoffice/users/$from/move"

    /** A user with that many cards. */
    private fun user(
        name: String,
        cards: Int = 0,
    ): Client =
        server.signedIn(name).also {
            if (cards > 0) Phone(it).syncAll(List(cards) { add() })
        }

    private fun cardsOf(client: Client) = Phone(client).fresh().size

    private fun Browser.write(
        from: String,
        to: String,
        name: String,
    ) = submit(get(ask(from, to)), action(from), "name" to name)

    private fun Page.assertAsksNothing() = assertThat(html).doesNotContain("name=\"name\"")

    @Nested
    inner class TheChoice {

        @Test
        fun `the user's page links to the move only when they have cards`() {
            val anna = user("anna", cards = 2)
            val ben = user("ben")
            val carl = user("carl")
            val removed = add()
            Phone(carl).sync(removed, remove(removed.copyId))
            val browser = Backoffice.signedIn()

            assertThat(browser.get("/backoffice/users/${anna.id()}").links).contains(action(anna.id()))
            for (other in listOf(ben, carl)) {
                assertThat(browser.get("/backoffice/users/${other.id()}").links).doesNotContain(action(other.id()))
                val page = browser.get(action(other.id()))
                assertThat(page.status).isEqualTo(200)
                assertThat(page.text).contains("has no cards, so there is nothing to move")
                assertThat(page.links).noneMatch { "/move?to=" in it }
            }
        }

        @Test
        fun `the list says who has the cards, who has some already, and who can be chosen`() {
            val anna = user("anna", cards = 2)
            val ben = user("ben", cards = 1)
            val carl = user("carl")
            val dora = user("dora")
            val browser = Backoffice.signedIn()
            val carlId = carl.id()
            val doraId = dora.id()
            val annaId = anna.id()
            val benId = ben.id()
            browser.submit(
                browser.get("/backoffice/users/$doraId"),
                "/backoffice/users/$doraId/turn-off",
            )

            val page = browser.get(action(annaId))

            assertThat(page.text).contains("Who is to have all 2 cards")
            assertThat(page.rows.drop(1).map { listOf(it[0], it[2], it[3]) })
                .contains(
                    listOf("anna", "2", "Has them now"),
                    listOf("ben", "1", "Has cards already"),
                    listOf("carl", "0", "Choose"),
                    listOf("dora Turned off", "0", "Choose"),
                )
            assertThat(page.links)
                .contains(ask(annaId, carlId), ask(annaId, doraId))
                .doesNotContain(ask(annaId, annaId), ask(annaId, benId))
            assertThat(browser.get(ask(annaId, doraId)).text).contains("dora is turned off, and can't see any cards")
        }
    }

    @Nested
    inner class BeforeItIsDone {

        @Test
        fun `the question shows both names, how many cards and when they were active, and nothing about the cards`() {
            val sync = server.sync()
            sync.sets(set("en/moss1"))
            val ids = (1..12).map { "en/moss1-$it" }
            sync.cards(*ids.map { card(it) }.toTypedArray())
            sync.prices("2030-06-14", *ids.map { price(it, 1234) }.toTypedArray())
            val anna = user("anna")
            Phone(anna).syncAll(
                ids.map {
                    add(
                        card =
                            mapOf(
                                "id" to it,
                                "name" to "Pebblit",
                                "number" to "1",
                                "setID" to "moss1",
                                "setName" to "Moss Hollow",
                                "versions" to listOf("normal"),
                            ),
                    )
                },
            )
            val ben = user("ben")
            server.settled()
            val browser = Backoffice.signedIn()

            val pages =
                listOf(browser.get(action(anna.id())), browser.get(ask(anna.id(), ben.id())))

            assertThat(pages[1].text)
                .contains("Move the cards of anna to ben?")
                .contains("From anna Cards now 12 Afterwards None Last active 15 June 2030, 14:00")
                .contains("To ben Cards now None Afterwards 12 Last active 15 June 2030, 14:00")
                .contains("anna is signed in on 1 device")
                .contains("write the name of the user who is to have the cards: ben")
            for (page in pages) {
                assertThat(page.status).isEqualTo(200)
                for (secret in listOf("EUR", "Pebblit", "Moss Hollow", "moss1", "Japanese", "English", "12.34")) {
                    assertThat(page.html).doesNotContain(secret)
                }
                // The value of the twelve together.
                assertThat(page.text).doesNotContain("148", "about 150")
            }
        }

        @Test
        fun `says why it can't be done, and asks for nothing`() {
            val anna = user("anna", cards = 1)
            val ben = user("ben", cards = 1)
            val carl = user("carl")
            val dora = user("dora")
            val browser = Backoffice.signedIn()

            for ((address, reason) in listOf(
                ask(anna.id(), anna.id()) to "It is the same user",
                ask(carl.id(), dora.id()) to "There are no cards to move",
                ask(anna.id(), ben.id()) to "has some already, and two portfolios are never put together",
            )) {
                val page = browser.get(address)
                assertThat(page.status).describedAs(reason).isEqualTo(200)
                assertThat(page.text).contains("This can't be done.", reason).doesNotContain("Afterwards")
                page.assertAsksNothing()
            }
        }

        @Test
        fun `says so when the two have more cards together than a portfolio can have`() {
            val anna = user("anna", cards = 1)
            val ben = user("ben")
            val removed = add()
            Phone(ben).sync(removed, remove(removed.copyId))
            // Only in the database, as so many take long to send.
            server.jdbcTemplate.update(
                """WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 199999)
                   INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition,
                       added_at, removed_at, rev)
                   SELECT ?, 'filler-' || CAST(i AS TEXT), 'en/moss-1', '{}', '', '', 1, NULL, 0 FROM n""",
                anna.id(),
            )

            val page = Backoffice.signedIn().get(ask(anna.id(), ben.id()))

            assertThat(page.text).contains("it is more cards than a portfolio can have")
            page.assertAsksNothing()
        }
    }

    @Nested
    inner class TheMove {

        @Test
        fun `a wrong or missing name moves nothing`() {
            val anna = user("anna", cards = 2)
            val ben = user("ben")
            val browser = Backoffice.signedIn()
            val from = anna.id()
            val to = ben.id()

            for (wrong in listOf("", "anna", "be", "benn", to)) {
                val answer = browser.write(from, to, wrong)
                assertThat(answer.status).describedAs(wrong).isEqualTo(400)
                assertThat(answer.text).contains("That isn't the name", "Nothing was moved")
            }
            val withoutName = browser.post(action(from), browser.get(ask(from, to)).form(action(from)))
            assertThat(withoutName.status).isEqualTo(400)

            assertThat(cardsOf(anna)).isEqualTo(2)
            assertThat(cardsOf(ben)).isZero()
        }

        @Test
        fun `the right name moves the cards, the other user's page says how to undo it, and that works`() {
            val anna = user("Anna", cards = 2)
            val ben = user("Ben")
            val browser = Backoffice.signedIn()
            val from = anna.id()
            val to = ben.id()

            val answer = browser.write(from, to, " bEN ")

            assertThat(answer.status).describedAs(answer.text).isEqualTo(303)
            assertThat(answer.location).isEqualTo("/backoffice/users/$to?done=portfolio-moved")
            assertThat(cardsOf(anna)).isZero()
            assertThat(cardsOf(ben)).isEqualTo(2)
            val page = browser.get(answer.location!!)
            assertThat(page.text)
                .contains("The cards are moved to this user")
                .contains("To undo it, move the cards back from here.")
            assertThat(page.links).contains(action(to))

            assertThat(browser.get(action(to)).links).contains(ask(to, from))
            assertThat(browser.write(to, from, "anna").location)
                .isEqualTo("/backoffice/users/$from?done=portfolio-moved")
            assertThat(cardsOf(anna)).isEqualTo(2)
            assertThat(cardsOf(ben)).isZero()
            assertThat(
                browser
                    .get("/backoffice/maintenance")
                    .rows
                    .drop(1)
                    .map { it.drop(1) },
            ).containsExactly(
                listOf("mira here", "Moved the portfolio Ben to Anna, 2 cards"),
                listOf("mira here", "Moved the portfolio Anna to Ben, 2 cards"),
            )
        }

        @Test
        fun `a move that isn't possible any more is refused, and changes nothing`() {
            val anna = user("anna", cards = 2)
            val ben = user("ben")
            val browser = Backoffice.signedIn()
            val from = anna.id()
            val asked = browser.get(ask(from, ben.id()))
            Phone(ben).sync(add())

            val answer = browser.submit(asked, action(from), "name" to "ben")

            assertThat(answer.status).isEqualTo(409)
            assertThat(answer.text).contains("Nothing was moved")
            assertThat(cardsOf(anna)).isEqualTo(2)
            assertThat(cardsOf(ben)).isEqualTo(1)
            assertThat(browser.get("/backoffice/maintenance").text).contains("Nothing yet")
        }

        @Test
        fun `a user who isn't there is not found`() {
            val anna = user("anna", cards = 1)
            val browser = Backoffice.signedIn()
            val from = anna.id()
            val token = browser.get("/backoffice").form("/backoffice/sign-out")

            assertThat(browser.get(action("nobody")).status).isEqualTo(404)
            assertThat(browser.get(ask(from, "nobody")).status).isEqualTo(404)
            assertThat(browser.get(ask("nobody", from)).status).isEqualTo(404)
            for ((first, second) in listOf(from to "nobody", "nobody" to from)) {
                val answer = browser.post(action(first), token + ("to" to second) + ("name" to "anna"))
                assertThat(answer.status).describedAs("$first to $second").isEqualTo(404)
            }
            assertThat(cardsOf(anna)).isEqualTo(1)
        }

        @Test
        fun `nothing is moved without the form's token, or by a browser that isn't signed in`() {
            val anna = user("anna", cards = 1)
            val ben = user("ben")
            val from = anna.id()
            val to = ben.id()
            val browser = Backoffice.signedIn()
            val fields = mapOf("to" to to, "name" to "ben")

            assertThat(browser.post(action(from), fields).status).isEqualTo(403)

            val stranger = Browser(server)
            for (address in listOf(action(from), ask(from, to))) {
                val page = stranger.get(address)
                assertThat(page.status).describedAs(address).isEqualTo(303)
                assertThat(page.html).doesNotContain("anna", "ben")
            }
            val token = browser.get(ask(from, to)).form(action(from))
            assertThat(stranger.post(action(from), token + fields).status).isIn(303, 401, 403)

            assertThat(cardsOf(anna)).isEqualTo(1)
            assertThat(cardsOf(ben)).isZero()
        }
    }
}
