package dk.frankbille.kortopia.server

import dk.frankbille.kortopia.server.catalog.card
import dk.frankbille.kortopia.server.catalog.cards
import dk.frankbille.kortopia.server.catalog.price
import dk.frankbille.kortopia.server.catalog.prices
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.alter
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.tuple
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import tools.jackson.databind.JsonNode
import java.time.LocalDate
import javax.sql.DataSource

/** A database with data in it, as the version before left it, gets this version. Everything here is made up. */
class UpgradeTest {
    /** The day of the newest prices: the day before the clock of the tests. */
    private val newest = LocalDate.parse("2030-06-14").toEpochDay()

    private fun day(offset: Int) = LocalDate.ofEpochDay(newest + offset).toString()
    private fun noon(offset: Int) = (newest + offset) * 86_400_000 + 36_000_000

    @Test
    fun `a database from the version before gets the value of each day, and nothing else changes`() {
        lateinit var before: Map<String, List<Map<String, Any?>>>
        val server = Server(
            prepare = { database ->
                fillVersionOne(database)
                before = rows(JdbcTemplate(database))
            },
        )
        server.use {
            workedOut(server)
            assertThat(rows(server.db.jdbc)).isEqualTo(before)

            val anna = server.signedIn("anna")
            val bo = server.signedIn("bo")
            // The third day has no prices, and removed copies count until the day they were removed.
            assertThat(values(anna)).containsExactly(
                tuple(day(-4), 300L, 2, 0, null, null),
                tuple(day(-3), 1420L, 3, 0, 20L, 1100L),
                tuple(day(-2), 1420L, 3, 3, 0L, 0L),
                tuple(day(-1), 1030L, 2, 0, -180L, -210L),
                tuple(day(0), 1340L, 2, 0, 310L, 0L),
            )
            assertThat(values(bo)).containsExactly(
                tuple(day(-1), 900L, 1, 0, null, null),
                tuple(day(0), 1200L, 1, 0, 300L, 0L),
            )
            assertThat(values(server.admin())).isEmpty()

            val phone = Phone(anna)
            phone.sync()
            assertThat(phone.copies.keys).containsExactlyInAnyOrder(FIRST, SECOND)
            assertThat(phone.sync(add(card = moss(1)) + ("at" to noon(0)))).isEmpty()
            workedOut(server)
            assertThat(values(anna).last()).isEqualTo(tuple(day(0), 1480L, 3, 0, 310L, 140L))
            assertThat(phone.sync(alter(FIRST, version = "reverse"))).isEmpty()

            val sync = server.sync()
            sync.cards(card("en/moss-3"))
            sync.prices(
                day(1), price("en/moss-1", 150), price("en/moss-1", 250, "reverse"), price("en/moss-2", 1300), price("en/moss-3", 500),
            )
            workedOut(server)
            // The changed copy is the reverse from today, and the days before stay.
            assertThat(values(anna).takeLast(2)).containsExactly(
                tuple(day(0), 1480L, 3, 0, 310L, 140L),
                tuple(day(1), 1700L, 3, 0, 110L, 110L),
            )
            assertThat(values(bo).last()).isEqualTo(tuple(day(1), 1300L, 1, 0, 100L, 0L))
        }
    }

    private fun values(client: Client): List<org.assertj.core.groups.Tuple> {
        val answer = client.get("/portfolio/values")
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        // Sorted by day, as they come in the order they changed.
        return answer["days"].toList().sortedBy { it.get("day").asString() }.map {
            assertThat(it.get("source").asString()).isEqualTo("cardmarket")
            tuple(
                it.get("day").asString(), it.get("value").asLong(), it.get("copies").asInt(), it.get("olderPrice").asInt(),
                it.number("fromPrices"), it.number("fromCards"),
            )
        }
    }

    private fun JsonNode.number(field: String) = get(field)?.asLong()

    private fun workedOut(server: Server) {
        val end = System.nanoTime() + 10_000_000_000
        while (server.db.jdbc.queryForObject("SELECT COUNT(*) FROM portfolio_value_work WHERE from_day IS NOT NULL", Int::class.java) != 0) {
            check(System.nanoTime() < end) { "The values weren't worked out in 10 s" }
            Thread.sleep(20)
        }
    }

    private fun rows(jdbc: JdbcTemplate) = mapOf(
        "portfolio_copy" to "user_id, id", "price_point" to "series_id, day", "app_user" to "id",
    ).mapValues { (table, order) -> jdbc.queryForList("SELECT * FROM $table ORDER BY $order") }

    private fun moss(number: Int) = mapOf(
        "id" to "en/moss-$number", "name" to "Pebblit", "number" to "$number", "setID" to "moss", "setName" to "Moss Hollow",
        "versions" to listOf("normal", "reverse"),
    )

    private fun fillVersionOne(database: DataSource) {
        Flyway.configure().dataSource(database).target("1").load().migrate()
        val jdbc = JdbcTemplate(database)
        fun insert(table: String, vararg values: Any?) {
            jdbc.update("INSERT INTO $table VALUES (${values.joinToString { "?" }})", *values)
        }

        insert("card_set", "en/moss", "en", """{"id":"en/moss","name":"Moss Hollow"}""", false, 1, 0)
        for (n in 1..2) {
            val body = """{"id":"en/moss-$n","set":"en/moss","name":"Pebblit","number":"$n"}"""
            insert("card", "en/moss-$n", "en/moss", "en", n, body, "{}", null, null, false, 1, 0)
        }

        // By day, from four days before the newest one. The day in the middle is missing.
        val days = listOf(-4, -3, -1, 0)
        fun series(id: Int, card: Int, version: String, vararg amounts: Pair<Int?, Int?>) {
            val (market, low) = amounts.last()
            insert("price_series", id, "en/moss-$card", "en", version, "cardmarket", "EUR", newest, market, low, 1)
            days.zip(amounts).forEach { (day, amount) -> insert("price_point", id, newest + day, amount.first, amount.second) }
        }
        series(1, 1, "normal", 100 to 50, 110 to 50, 130 to 50, 140 to 50)
        series(2, 1, "reverse", 200 to null, 210 to null, 230 to null, 240 to null)
        // Without a market price, the low one counts.
        series(3, 2, "normal", 1000 to 500, 1100 to 500, null to 900, 1200 to 900)
        insert("price_source", "cardmarket", "EUR", newest)
        jdbc.update("UPDATE feed SET rev = 1")

        fun user(name: String, administrator: Boolean, rev: Int) =
            insert("app_user", "id-$name", name, name, null, null, false, null, administrator, false, rev, 0)
        user(Server.ADMIN, true, 0)
        user("anna", false, 2)
        user("bo", false, 1)

        fun copy(user: String, id: String, card: Int, version: String, added: Int, removed: Int?, rev: Int) = insert(
            "portfolio_copy", "id-$user", id, "en/moss-$card", Answer.mapper.writeValueAsString(moss(card)), version, "",
            noon(added), removed?.let(::noon), rev,
        )
        copy("anna", FIRST, 1, "normal", -10, null, 1)
        copy("anna", SECOND, 2, "normal", -3, null, 1)
        copy("anna", "00000000-0000-4000-8000-000000000003", 1, "reverse", -4, -1, 2)
        copy("bo", "00000000-0000-4000-8000-000000000004", 2, "normal", -1, null, 1)
    }

    private companion object {
        const val FIRST = "00000000-0000-4000-8000-000000000001"
        const val SECOND = "00000000-0000-4000-8000-000000000002"
    }
}
