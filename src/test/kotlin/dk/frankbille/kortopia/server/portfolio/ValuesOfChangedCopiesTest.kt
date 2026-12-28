package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.catalog.price
import dk.frankbille.kortopia.server.catalog.prices
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** How a changed copy counts. Today is 2030-06-15. */
class ValuesOfChangedCopiesTest {
    private val server = Server.shared
    private lateinit var sync: Client
    private lateinit var phone: Phone

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.withCards()
        phone = Phone(server.signedIn("anna"))
    }

    private fun news(cursor: String? = null) = server.news(phone.client, cursor)

    private fun days() = news().june

    private fun versions(vararg days: Int) = days.forEach {
        sync.prices(june(it), price("en/moss-1", 100), price("en/moss-1", 300, version = "reverse"), price("en/moss-1", 700, version = "holo"))
    }

    private fun values() = days().toSortedMap().values.map { it.value }

    @Test
    fun `a changed version counts from when it was changed on the phone`() {
        versions(10, 11, 12, 13, 14, 15)
        val add = have(at(10))
        phone.does(add)

        phone.does(altered(add.copyId, at(13), version = "reverse"))

        assertThat(days()[12]).isEqualTo(Day(100))
        assertThat(days()[13]).isEqualTo(Day(300, fromCards = 200))
        assertThat(values()).containsExactly(100, 100, 100, 300, 300, 300)
    }

    @Test
    fun `a change without a time counts from when it arrives`() {
        versions(13, 14, 15)
        val add = have(at(13))
        phone.does(add)

        phone.does(altered(add.copyId, null, version = "reverse"))

        assertThat(values()).containsExactly(100, 100, 300)
    }

    @Test
    fun `of two changes on a day the last one counts`() {
        versions(12, 13, 14)
        val there = have(at(12))
        val back = have(at(12))
        phone.does(there, back)

        phone.does(altered(there.copyId, at(13, "08:00:00"), version = "reverse"), altered(back.copyId, at(13, "08:00:00"), version = "reverse"))
        phone.does(altered(there.copyId, at(13, "09:00:00"), version = "holo"), altered(back.copyId, at(13, "09:00:00"), version = "normal"))

        assertThat(values()).containsExactly(200, 800, 800)
    }

    @Test
    fun `changes on several days each count from their own day, also in the request that adds the copy`() {
        versions(10, 11, 12, 13, 14)
        val add = have(at(10))

        phone.does(add, altered(add.copyId, at(11), version = "reverse"), altered(add.copyId, at(13), version = "holo"))

        assertThat(values()).containsExactly(100, 300, 300, 700, 700)
    }

    @Test
    fun `an older change that arrives last can't count from before the one it replaces`() {
        versions(10, 11, 12, 13, 14)
        val add = have(at(10))
        phone.does(add)
        val tablet = Phone(server.signedIn("anna", "two"))
        phone.does(altered(add.copyId, at(13), version = "reverse"))

        tablet.does(altered(add.copyId, at(11), version = "holo"))

        assertThat(values()).containsExactly(100, 100, 100, 700, 700)
    }

    @Test
    fun `a change can't count from before the copy was added`() {
        versions(10, 11, 12, 13)
        val add = have(at(12))
        phone.does(add)

        phone.does(altered(add.copyId, at(10), version = "reverse"))

        assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(300), 13 to Day(300)))
    }

    private fun past() = server.db.jdbc.query("SELECT copy_id, until_at, version, condition FROM portfolio_copy_past ORDER BY until_at") { rs, _ ->
        listOf(rs.getString(1), rs.getLong(2), rs.getString(3), rs.getString(4))
    }

    @Test
    fun `a change that changes nothing is not remembered and tells nothing`() {
        sync.daily(12, 13)
        val add = have(at(12), condition = "mint")
        phone.does(add)
        val cursor = news().cursor

        phone.does(altered(add.copyId, at(13), version = "normal", condition = "mint"))

        assertThat(news(cursor).cursor).isEqualTo(cursor)
        assertThat(past()).isEmpty()
    }

    @Test
    fun `a changed condition is remembered, and doesn't change the value`() {
        sync.daily(12, 13, 14)
        val add = have(at(12), condition = "mint")
        phone.does(add)
        val cursor = news().cursor

        phone.does(altered(add.copyId, at(13), condition = "worn"))

        assertThat(past()).containsExactly(listOf(add.copyId, at(13), "normal", "mint"))
        val news = news(cursor)
        assertThat(news.days).isEmpty()
        assertThat(news.cursor).isEqualTo(cursor)
    }

    @Test
    fun `a change of price on the day of a new condition still comes from prices`() {
        sync.daily(12)
        sync.daily(13, market = 150)
        val add = have(at(12), condition = "mint")
        phone.does(add)

        phone.does(altered(add.copyId, at(13), condition = "worn"))

        // The copy had a price on both days, and the condition has no part in the price.
        assertThat(days()[13]).isEqualTo(Day(150, fromPrices = 50))
    }
}
