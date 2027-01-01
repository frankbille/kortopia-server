package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.gradedPrice
import dk.frankbille.kortopia.server.fixture.gradedPrices
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.alter
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.graded
import dk.frankbille.kortopia.server.portfolio.move.PortfolioMoveService
import dk.frankbille.kortopia.server.portfolio.pebblit
import dk.frankbille.kortopia.server.portfolio.remove
import dk.frankbille.kortopia.server.portfolio.restore
import dk.frankbille.kortopia.server.portfolio.withCards
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.user.UserService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.Base64

/** `GET /portfolio/graded-prices`. Today is 2030-06-15. */
class GradedPriceControllerTest {

    private val server = Server.shared

    private lateinit var sync: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.withCards()
    }

    private fun phone(user: String = "anna") = Phone(server.signedIn(user))

    private fun ask(
        phone: Phone,
        cursor: String? = null,
        limit: Int? = null,
    ): Answer {
        val query = listOfNotNull(cursor?.let { "cursor=$it" }, limit?.let { "limit=$it" }).joinToString("&")
        return phone.client.get("/portfolio/graded-prices?$query").also {
            assertThat(it.status).describedAs(it.text).isEqualTo(200)
        }
    }

    private fun Answer.prices() = get("prices").values().map { it["card"].asString() to it["market"]?.asLong() }

    private val Answer.cursor get() = get("cursor").asString()

    private fun deliver(
        number: Int,
        market: Long?,
        day: Int = 15,
    ) = sync.gradedPrices("2030-06-$day", gradedPrice("en/moss-$number", market))

    private fun addCard(
        phone: Phone,
        number: Int,
        copy: String? = null,
    ): String {
        val change = copy?.let { add(copy = it, card = pebblit(number)) } ?: add(card = pebblit(number))
        phone.sync(change)
        return change.copyId
    }

    @Nested
    inner class WhatComes {

        @Test
        fun `a copy added after the cursor gets the price, though the price is the same since long`() {
            deliver(1, 100)
            deliver(2, 200)
            val anna = phone()
            addCard(anna, 1)
            val first = ask(anna)
            assertThat(first.prices()).containsExactly("en/moss-1" to 100L)

            addCard(anna, 2)

            val next = ask(anna, first.cursor)
            assertThat(next.prices()).containsExactly("en/moss-2" to 200L)
            assertThat(ask(anna, next.cursor).prices()).isEmpty()
        }

        @Test
        fun `a copy that is graded later brings the price again`() {
            deliver(1, 100)
            val anna = phone()
            val copy = addCard(anna, 1)
            val cursor = ask(anna).cursor
            assertThat(ask(anna, cursor).prices()).isEmpty()

            anna.sync(alter(copy, grading = graded()))

            assertThat(ask(anna, cursor).prices()).containsExactly("en/moss-1" to 100L)
        }

        @Test
        fun `a copy that is brought back gets what happened to the price meanwhile`() {
            deliver(1, 100, day = 13)
            deliver(2, 200, day = 13)
            val anna = phone()
            val first = addCard(anna, 1)
            val second = addCard(anna, 2)
            var cursor = ask(anna).cursor
            anna.sync(remove(first), remove(second))
            deliver(1, 150, day = 14)
            deliver(2, null, day = 14)

            val without = ask(anna, cursor)
            assertThat(without.prices()).isEmpty()
            cursor = without.cursor
            anna.sync(restore(first), restore(second))

            assertThat(ask(anna, cursor).prices()).containsExactly("en/moss-1" to 150L, "en/moss-2" to null)
        }

        @Test
        fun `only the cards of the user, also with another user's cursor`() {
            deliver(1, 100)
            deliver(2, 200)
            val anna = phone()
            val bert = phone("bert")
            addCard(anna, 1)
            addCard(bert, 2)

            assertThat(ask(anna).prices()).containsExactly("en/moss-1" to 100L)
            assertThat(ask(bert).prices()).containsExactly("en/moss-2" to 200L)
            assertThat(anna.client.get("/portfolio/graded-prices?cursor=${ask(bert).cursor}").status).isEqualTo(410)
        }

        @Test
        fun `a portfolio that is moved takes its prices along`() {
            deliver(1, 100)
            val anna = phone()
            val bert = phone("bert")
            addCard(anna, 1)
            val annaCursor = ask(anna).cursor
            val bertCursor = ask(bert).cursor
            val users = server.bean<UserService>()

            server.bean<PortfolioMoveService>().movePortfolio(
                server.bean<SessionService>().authenticate(server.admin().key!!)!!,
                users.findUserByLogin("anna")!!.id,
                users.findUserByLogin("bert")!!.id,
            )

            assertThat(ask(bert, bertCursor).prices()).containsExactly("en/moss-1" to 100L)
            assertThat(ask(anna, annaCursor).prices()).isEmpty()
        }
    }

    @Nested
    inner class Pages {

        @Test
        fun `pages give everything once, and then nothing`() {
            (1..3).forEach { deliver(it, it * 10L) }
            val anna = phone()
            (1..3).forEach { addCard(anna, it) }

            val seen = ArrayList<Pair<String, Long?>>()
            var cursor: String? = null
            do {
                val answer = ask(anna, cursor, limit = 1)
                seen += answer.prices()
                cursor = answer.cursor
            } while (answer["more"].asBoolean())

            assertThat(seen).containsExactly("en/moss-1" to 10L, "en/moss-2" to 20L, "en/moss-3" to 30L)
            val again = ask(anna, cursor, limit = 1)
            assertThat(again.prices()).isEmpty()
            assertThat(again.cursor).isEqualTo(cursor)
        }

        @Test
        fun `nothing is missed when a price and a copy change in the middle of the pages`() {
            (1..3).forEach { deliver(it, it * 10L, day = 13) }
            val anna = phone()
            addCard(anna, 2)
            addCard(anna, 3)
            val first = ask(anna, limit = 1)
            assertThat(first.prices()).containsExactly("en/moss-2" to 20L)

            // One that has been sent, and a card whose series comes before it.
            deliver(2, 21, day = 14)
            addCard(anna, 1)

            val seen = HashMap<String, Long?>()
            var answer = first
            var rounds = 0
            while (rounds < 3) {
                answer = ask(anna, answer.cursor, limit = 1)
                seen.putAll(answer.prices())
                if (!answer["more"].asBoolean()) rounds++
            }
            assertThat(
                seen,
            ).containsEntry("en/moss-1", 10L).containsEntry("en/moss-2", 21L).containsEntry("en/moss-3", 30L)
            assertThat(ask(anna, answer.cursor).prices()).isEmpty()
        }
    }

    @Nested
    inner class Refusing {

        private fun status(
            phone: Phone,
            query: String,
        ) = phone.client.get("/portfolio/graded-prices?$query").status

        private fun withKey(
            cursor: String,
            key: String,
        ): String {
            val parts = String(Base64.getUrlDecoder().decode(cursor)).split('.', limit = 4)
            val text = (parts.take(3) + key).joinToString(".")
            return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
        }

        @Test
        fun `a cursor that isn't one, and a limit that is too low or high`() {
            deliver(1, 100)
            val anna = phone()
            addCard(anna, 1)
            val cursor = ask(anna).cursor

            assertThat(status(anna, "cursor=nonsense")).isEqualTo(400)
            for (key in listOf("", "x", "1.2", "1.x.1.1", "-1", "1.99999999999.1.1")) {
                assertThat(status(anna, "cursor=${withKey(cursor, key)}")).describedAs(key).isEqualTo(400)
            }
            for (key in listOf("999", "0.1.999.0", "0.1.0.999")) {
                assertThat(status(anna, "cursor=${withKey(cursor, key)}")).describedAs(key).isEqualTo(410)
            }
            assertThat(status(anna, "limit=0")).isEqualTo(400)
            assertThat(status(anna, "limit=10001")).isEqualTo(400)
        }

        @Test
        fun `only a signed in user`() {
            assertThat(server.anonymous().get("/portfolio/graded-prices").status).isEqualTo(401)
        }
    }
}
