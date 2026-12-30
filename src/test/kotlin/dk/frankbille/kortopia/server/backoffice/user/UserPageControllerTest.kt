package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.graded
import dk.frankbille.kortopia.server.portfolio.remove
import dk.frankbille.kortopia.server.user.User
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration

class UserPageControllerTest {

    private val server get() = Backoffice.server

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun Client.id() = get("/me")["id"].asString()

    private fun Browser.list() = get("/backoffice/users").rows.drop(1)

    private fun Browser.act(
        id: String,
        action: String,
        vararg fields: Pair<String, String>,
        from: String = "/backoffice/users/$id",
    ) = submit(get(from), "/backoffice/users/$id/$action", *fields)

    private fun number(
        table: String,
        user: String,
    ) = server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $table WHERE user_id = ?", Int::class.java, user)!!

    /** [number] cards in Japanese and three in English, of which one has no price. */
    private fun fill(number: Int) {
        val sync = server.sync()
        sync.sets(set("ja/koke1"), set("en/moss1"))
        val japanese = (1..number).map { "ja/koke1-$it" }
        val english = (1..3).map { "en/moss1-$it" }
        sync.cards(*(japanese + english).map { card(it) }.toTypedArray())
        sync.prices("2030-06-14", *(japanese + english.drop(1)).map { price(it, 1234) }.toTypedArray())
    }

    private fun mine(
        id: String,
        condition: String? = null,
        grading: Map<String, Any>? = null,
    ) = add(
        condition = condition,
        grading = grading,
        card =
            mapOf(
                "id" to id,
                "name" to "Pebblit",
                "number" to "1",
                "setID" to "x",
                "setName" to "Moss Hollow",
                "versions" to listOf("normal"),
            ),
    )

    @Nested
    inner class TheList {

        @Test
        fun `the list says who is what, when they were active, and on how many devices`() {
            server.admin()
            val theo = server.signedIn("theo", "iPhone")
            server.signedIn("theo", "iPad")
            Backoffice.person("person-1", "mira", "users", "admins")
            Backoffice.signInToTheApp()
            val browser = Backoffice.signedIn()
            Backoffice.person("person-2", "nora@example.org", "admins")
            Backoffice.signedIn()
            server.clock.forward(Duration.ofHours(3))
            server.createUser("ada")
            assertThat(theo.get("/me").status).isEqualTo(200)

            assertThat(browser.list()).containsExactly(
                listOf("ada", "User", "Not known", "0"),
                listOf(Server.ADMIN, "User and administrator", "3 hours ago", "1"),
                listOf("mira", "User and administrator", "3 hours ago", "1"),
                listOf("theo", "User", "just now", "2"),
            )
            // An administrator who has no user. Only the first part of an email is shown.
            val page = browser.get("/backoffice/users")
            assertThat(page.text)
                .contains("Administrators without a user")
                .contains("nora Last signed in here 3 hours ago")
                .doesNotContain("example.org")

            // The provider says that she no longer is one.
            Backoffice.person("person-2", "nora@example.org", "users")
            Browser(server).also { it.cookies += browser.cookies }
            Backoffice.signInToTheApp()
            Backoffice.person("person-1", "mira", "users")
            Backoffice.signInToTheApp()
            assertThat(browser.get("/backoffice/users").status).isEqualTo(303)
        }

        @Test
        fun `an id that isn't there, or is nonsense, is only not found`() {
            val browser = Backoffice.signedIn()
            val token = browser.get("/backoffice").form("/backoffice/sign-out")
            for (id in listOf("nobody", "%27%20OR%201=1", "x".repeat(3000))) {
                assertThat(browser.get("/backoffice/users/$id").status).describedAs(id).isIn(400, 404)
                assertThat(browser.post("/backoffice/users/$id/turn-off", token).status).describedAs(id).isIn(400, 404)
                assertThat(browser.post("/backoffice/users/$id/delete", token + ("name" to "")).status)
                    .describedAs(id)
                    .isIn(400, 404)
                assertThat(browser.post("/backoffice/keys/$id/withdraw", token).status).describedAs(id).isIn(400, 404)
            }
        }
    }

    @Nested
    inner class Portfolios {

        @Test
        fun `a portfolio is only numbers, and they don't tell which cards it is`() {
            fill(12)
            val theo = server.signedIn("theo")
            val phone = Phone(theo)
            val first = mine("ja/koke1-1")
            phone.syncAll((1..12).map { mine("ja/koke1-$it") } + (1..3).map { mine("en/moss1-$it") } + first)
            server.clock.forward(Duration.ofDays(2))
            phone.sync(remove(first.copyId))
            val page = Backoffice.signedIn().get("/backoffice/users/${theo.id()}")

            assertThat(page.text)
                .contains("Cards 15 Different cards 15 Last change 17 June 2030")
                .contains("Japanese 12 English Fewer than 5")
            // 14 times 12.34 is 172.76.
            assertThat(page.rows).contains(listOf("cardmarket, EUR", "about 170 EUR", "Fewer than 5"))
            assertThat(page.text).doesNotContain("172")
            for (secret in listOf(
                "Pebblit",
                "Moss Hollow",
                "koke1",
                "moss1",
            )) {
                assertThat(page.html).doesNotContain(secret)
            }
        }

        @Test
        fun `a graded copy is worth the whole price whatever its condition, and no page shows its number`() {
            fill(12)
            val theo = server.signedIn("theo")
            server.signedIn("ada")
            val slab = graded("tag", "9", "A0000001")
            Phone(theo).syncAll(
                (1..12).map { mine("ja/koke1-$it", "poor", slab) } +
                    (1..2).map { mine("en/moss1-${it + 1}", "poor", slab) },
            )
            val browser = Backoffice.signedIn()
            val id = theo.id()
            val page = browser.get("/backoffice/users/$id")

            // 14 times 12.34 is 172.76, and 30% of it would be about 50.
            assertThat(page.rows).contains(listOf("cardmarket, EUR", "about 170 EUR", "Fewer than 5"))
            val other = server.signedIn("ada").id()
            for (path in listOf(
                "/backoffice/users",
                "/backoffice/users/$id",
                "/backoffice/users/$id/delete",
                "/backoffice/users/$id/move",
                "/backoffice/users/$id/move?to=$other",
            )) {
                val shown = browser.get(path)
                assertThat(shown.status).describedAs(path).isEqualTo(200)
                assertThat(shown.html).describedAs(path).doesNotContain("A0000001")
            }
        }

        @Test
        fun `with few cards, neither the value nor the languages are there`() {
            fill(9)
            val theo = server.signedIn("theo")
            Phone(theo).syncAll((1..9).map { mine("ja/koke1-$it") } + mine("ja/koke1-1"))
            val page = Backoffice.signedIn().get("/backoffice/users/${theo.id()}")
            assertThat(page.text).contains("Cards 10 Different cards 9").contains("could tell which cards they are")
            assertThat(page.html).doesNotContain("EUR").doesNotContain("Japanese").doesNotContain("without a price")
        }

        @Test
        fun `a source with prices for few of the cards doesn't tell that they are there`() {
            fill(12)
            val theo = server.signedIn("theo")
            Phone(theo).syncAll((1..12).map { mine("ja/koke1-$it") })
            val sync = server.sync()
            for (n in 1..3) sync.prices("2030-06-14", price("ja/koke1-$n", 5000), source = "made-up-$n")
            sync.prices("2030-06-14", *(1..5).map { price("ja/koke1-$it", 5000) }.toTypedArray(), source = "too-few")
            sync.prices("2030-06-14", *(1..6).map { price("ja/koke1-$it", 5000) }.toTypedArray(), source = "half")
            server.settled()
            val browser = Backoffice.signedIn()
            val page = browser.get("/backoffice/users/${theo.id()}")
            assertThat(page.rows.map { it.first() }).contains("cardmarket, EUR", "half, EUR")
            assertThat(page.html).doesNotContain("made-up").doesNotContain("too-few")
            assertThat(browser.get("/backoffice/users/${theo.id()}/delete").text)
                .contains("What the portfolio was worth on each day")
        }
    }

    @Nested
    inner class WhatCanBeDone {

        @Test
        fun `signs a user out on one device, and on all`() {
            val phone = server.signedIn("theo", "iPhone")
            val tablet = server.signedIn("theo", "iPad")
            val other = server.signedIn("ada")
            val browser = Backoffice.signedIn()
            val id = phone.id()
            val session =
                server.jdbcTemplate.queryForObject(
                    "SELECT id FROM session WHERE device = 'iPhone'",
                    String::class.java,
                )!!
            assertThat(browser.act(id, "sign-out-device", "session" to session).location)
                .isEqualTo("/backoffice/users/$id?done=device-signed-out")
            assertThat(phone.get("/me").status).isEqualTo(401)
            assertThat(tablet.get("/me").status).isEqualTo(200)
            // Another user's device isn't theirs.
            val others =
                server.jdbcTemplate.queryForObject(
                    "SELECT id FROM session WHERE user_id = ?",
                    String::class.java,
                    other.id(),
                )!!
            for (wrong in listOf(
                session,
                others,
                "",
            )) {
                assertThat(browser.act(id, "sign-out-device", "session" to wrong).status).isEqualTo(404)
            }
            assertThat(browser.act(id, "sign-out").status).isEqualTo(303)
            assertThat(tablet.get("/me").status).isEqualTo(401)
            assertThat(other.get("/me").status).isEqualTo(200)
            assertThat(browser.get("/backoffice/users/$id").text).contains("No devices")
        }

        @Test
        fun `turning off keeps somebody out everywhere, and turning on gives them their cards back`() {
            Backoffice.person("person-2", "theo", "users", "admins")
            val phone = Backoffice.signInToTheApp()!!
            val theirs = Backoffice.signedIn()
            val card = add()
            Phone(phone).sync(card)
            val id = phone.id()
            Backoffice.person("person-1", "mira", "admins")
            val browser = Backoffice.signedIn()

            assertThat(browser.act(id, "turn-off").location).isEqualTo("/backoffice/users/$id?done=turned-off")
            assertThat(browser.get("/backoffice/users/$id?done=turned-off").text)
                .contains("The user is turned off, and signed out everywhere.")
            assertThat(browser.list().single { "theo" in it.first() }.first()).isEqualTo("theo Turned off")
            assertThat(phone.get("/me").status).isEqualTo(401)
            assertThat(theirs.get("/backoffice").status).isEqualTo(303)
            Backoffice.person("person-2", "theo", "users", "admins")
            assertThat(Backoffice.signInToTheApp()).isNull()
            assertThat(server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM backoffice_session", Int::class.java))
                .isEqualTo(1)

            assertThat(browser.act(id, "turn-on").status).isEqualTo(303)
            assertThat(phone.get("/me").status).describedAs("the old session is over").isEqualTo(401)
            assertThat(theirs.get("/backoffice").status).isEqualTo(303)
            assertThat(Phone(Backoffice.signInToTheApp()!!).fresh().keys).containsExactly(card.copyId)
        }

        @Test
        fun `deleting asks for the name, and takes everything but nobody else's`() {
            val theo = server.signedIn("Theo")
            val ada = server.signedIn("ada")
            for (client in listOf(theo, ada)) Phone(client).sync(add(), add())
            server.settled()
            val id = theo.id()
            val browser = Backoffice.signedIn()
            val ask = "/backoffice/users/$id/delete"
            assertThat(browser.get("/backoffice/users/$id").links).contains(ask)
            assertThat(browser.get(ask).text)
                .contains("This can't be undone")
                .contains("2 cards in the portfolio")
                .contains("signed out on 1 device")
                .contains("Their phone has a copy")

            for (wrong in listOf("", "ada", "The", "Theo2", id)) {
                val answer = browser.act(id, "delete", "name" to wrong, from = ask)
                assertThat(answer.status).describedAs(wrong).isEqualTo(400)
                assertThat(answer.text).contains("Nothing was deleted")
            }
            assertThat(browser.post(ask, browser.get(ask).form(ask)).status).isEqualTo(400)
            assertThat(theo.get("/me").status).isEqualTo(200)

            assertThat(browser.act(id, "delete", "name" to " theo ", from = ask).location)
                .isEqualTo("/backoffice/users?done=deleted")
            assertThat(theo.get("/me").status).isEqualTo(401)
            for (table in listOf(
                "session",
                "identity",
                "portfolio_copy",
                "portfolio_change",
                "portfolio_value",
                "user_activity",
            )) {
                assertThat(number(table, id)).describedAs(table).isZero()
            }
            assertThat(number("portfolio_copy", ada.id())).isEqualTo(2)
            for (action in listOf(
                "",
                "/delete",
            )) {
                assertThat(browser.get("/backoffice/users/$id$action").status).isEqualTo(404)
            }
        }

        @Test
        fun `somebody deleted, whom the provider lets in, gets a new and empty user, as the page says`() {
            Backoffice.person("person-2", "theo", "users")
            val phone = Backoffice.signInToTheApp()!!
            Phone(phone).sync(add())
            val id = phone.id()
            Backoffice.person("person-1", "mira", "admins")
            val browser = Backoffice.signedIn()
            val ask = "/backoffice/users/$id/delete"
            assertThat(browser.get(ask).text)
                .contains("they get a new user without any cards")
                .contains("turn the user off instead, or take them out of the group")
            browser.act(id, "turn-off")
            assertThat(browser.get(ask).text).contains("They are turned off now, and that is what keeps them out")
            browser.act(id, "delete", "name" to "theo", from = ask)

            Backoffice.person("person-2", "theo", "users")
            val again = Backoffice.signInToTheApp()!!
            assertThat(again.id()).isNotEqualTo(id)
            assertThat(Phone(again).fresh()).isEmpty()
            Backoffice.person("person-2", "theo", "others")
            assertThat(Backoffice.signInToTheApp()).isNull()
        }
    }
}
