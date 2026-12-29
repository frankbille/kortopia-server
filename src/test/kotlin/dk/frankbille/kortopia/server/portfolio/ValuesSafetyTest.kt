package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.TreeMap
import java.util.concurrent.Executors
import kotlin.random.Random

/** The cursor, who sees whose days, and what holds after much has happened. */
class ValuesSafetyTest {
    private val server = Server.shared
    private lateinit var sync: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.withCards()
    }

    private fun phone(user: String = "anna", device: String = "one") = Phone(server.signedIn(user, device))

    private fun news(phone: Phone, cursor: String? = null, limit: Int? = null) = server.news(phone.client, cursor, limit)

    private fun status(client: Client, query: String = "") = client.get("/portfolio/values?$query").status

    @Test
    fun `pages give every day once, and nothing new is an empty list that can be asked again`() {
        sync.daily(10, 11, 12, 13, 14)
        sync.prices(june(12), price("en/moss-1", 5), currency = "USD")
        val anna = phone()
        anna.does(have(at(10)))

        val paged = news(anna, limit = 1)

        assertThat(paged.days.map { it.name() }).doesNotHaveDuplicates().hasSize(6)
        assertThat(paged.byName).isEqualTo(news(anna).byName)
        repeat(2) {
            val again = news(anna, paged.cursor, limit = 1)
            assertThat(again.days).isEmpty()
            assertThat(again.cursor).isEqualTo(paged.cursor)
        }
    }

    @Test
    fun `a cursor from before anything was there gets all that comes later`() {
        val anna = phone()
        val empty = news(anna)
        sync.daily(12, 13)
        anna.does(have(at(12)))

        assertThat(news(anna, empty.cursor).june.keys).containsExactlyInAnyOrder(12, 13)
    }

    @Test
    fun `days that change between two pages are not lost`() {
        sync.daily(10, 11, 12, 13)
        val anna = phone()
        anna.does(have(at(10)))
        server.settled()
        val page = anna.client.get("/portfolio/values?limit=2")
        assertThat(page["more"].asBoolean()).isTrue()

        sync.daily(10, market = 70)

        val seen = page["days"].associate { it.name() to it.toDay() } + news(anna, page["cursor"].asString(), limit = 2).byName
        assertThat(seen).isEqualTo(news(anna).byName)
    }

    @Test
    fun `refuses a cursor that has expired or is broken, and a limit out of range`() {
        sync.daily(12, 13)
        val anna = phone()
        anna.does(have(at(12)))
        val cursor = news(anna).cursor

        val parts = String(Base64.getUrlDecoder().decode(cursor)).split('.', limit = 4)
        val wrongKey = Base64.getUrlEncoder().withoutPadding().encodeToString("${parts.take(3).joinToString(".")}.x.y".toByteArray())
        for (query in listOf("cursor=nonsense", "cursor=%21%21", "cursor=$wrongKey", "limit=0", "limit=10001", "limit=-1")) {
            assertThat(status(anna.client, query)).describedAs(query).isEqualTo(400)
        }
        assertThat(status(anna.client, "limit=10000")).isEqualTo(200)

        assertThat(server.admin().post("/admin/expire-cursors").status).isEqualTo(204)

        assertThat(status(anna.client, "cursor=$cursor")).isEqualTo(410)
        assertThat(news(anna).june.keys).containsExactlyInAnyOrder(12, 13)
    }

    @Test
    fun `nobody gets the days of another, also with the same copy id or the other's cursor`() {
        sync.daily(12, 13)
        val anna = phone("anna")
        val bert = phone("bert")
        val admin = Phone(server.admin())
        val add = have(at(12))
        anna.does(add)
        val annas = news(anna)

        for (other in listOf(bert, admin)) {
            assertThat(news(other).days).isEmpty()
            assertThat(status(other.client, "cursor=${annas.cursor}")).isEqualTo(410)
        }

        // The same id is a copy of their own.
        bert.does(have(at(12), copy = add.copyId, version = "reverse"), have(at(12), card = 2))
        sync.prices(june(13), price("en/moss-2", 5))
        assertThat(news(anna, annas.cursor).days).isEmpty()
        bert.does(gone(add.copyId, at(13)))
        assertThat(news(anna, annas.cursor).days).isEmpty()
        assertThat(news(anna).byName).isEqualTo(annas.byName)

        admin.does(have(at(13), copy = add.copyId))
        assertThat(news(admin).june).containsExactlyEntriesOf(mapOf(13 to first(100)))
        assertThat(news(anna).byName).isEqualTo(annas.byName)
    }

    @Test
    fun `only a signed in user gets days`() {
        assertThat(status(server.anonymous())).isEqualTo(401)
        assertThat(status(sync)).isEqualTo(403)
    }

    private fun rows() = listOf("portfolio_value", "portfolio_copy_past", "portfolio_value_work").map {
        server.db.jdbc.queryForObject("SELECT COUNT(*) FROM $it", Int::class.java)
    }

    @Test
    fun `deleting a user removes every row about their days`() {
        sync.daily(12, 13)
        val anna = phone("anna")
        val bert = phone("bert")
        for (one in listOf(anna, bert)) {
            val add = have(at(12))
            one.does(add, altered(add.copyId, at(13), version = "reverse"))
        }
        server.settled()
        assertThat(rows()).containsExactly(4, 2, 2)

        assertThat(anna.client.post("/me/delete", emptyMap<String, Any>()).status).isEqualTo(204)

        assertThat(rows()).containsExactly(2, 1, 1)
        sync.daily(14)
        assertThat(news(bert).june.keys).containsExactlyInAnyOrder(12, 13, 14)
    }

    @Test
    fun `a price of a card that only somebody else has doesn't move the cursor`() {
        sync.prices(june(13), price("en/moss-1", 100), price("en/moss-2", 10))
        val anna = phone("anna")
        anna.does(have(at(13)))
        phone("bert").does(have(at(13), card = 2))
        val cursor = news(anna).cursor

        sync.prices(june(13), price("en/moss-1", 100), price("en/moss-2", 20))

        val news = news(anna, cursor)
        assertThat(news.days).isEmpty()
        assertThat(news.cursor).isEqualTo(cursor)
    }

    // Against a calculation of its own --------------------------------------------------------------------------------

    private fun day(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneId.of("Europe/Berlin")).toLocalDate()

    /** What happened to a copy. [before] has the version it had until a time. */
    private class Copy(val id: String, val card: Int, val addedAt: Long, var version: String) {
        var removedAt: Long? = null
        val before = ArrayList<Pair<Long, String>>()
    }

    /** By card and version: the amount of each delivered day, null when a line said there is none. */
    private class Model {
        val copies = ArrayList<Copy>()
        val prices = HashMap<Pair<Int, String>, TreeMap<LocalDate, Long?>>()
        var newest: LocalDate? = null
    }

    /** One day after the other, as simple as it can be said. */
    private fun calculate(model: Model, from: LocalDate): Map<LocalDate, Day> {
        fun held(on: LocalDate): Map<Pair<Int, String>, Int> = model.copies
            .filter { copy -> day(copy.addedAt) <= on && copy.removedAt.let { it == null || day(it) > on } }
            .groupingBy { copy -> copy.card to (copy.before.firstOrNull { day(it.first) > on }?.second ?: copy.version) }
            .eachCount()

        fun amount(key: Pair<Int, String>, on: LocalDate): Long? = model.prices[key]?.floorEntry(on)?.value

        val newest = model.newest ?: return emptyMap()
        return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= newest }.associateWith { on ->
            val yesterday = on.minusDays(1)
            val now = held(on)
            val then = held(yesterday)
            var value = 0L
            var unpriced = 0
            var older = 0
            var fromPrices = 0L
            for ((key, count) in now) {
                val worth = amount(key, on)
                if (worth == null) {
                    unpriced += count
                    continue
                }
                value += count * worth
                if (model.prices.getValue(key)[on] == null) older += count
                amount(key, yesterday)?.let { fromPrices += minOf(count, then[key] ?: 0) * (worth - it) }
            }
            val valueThen = then.entries.sumOf { (key, count) -> count * (amount(key, yesterday) ?: 0) }
            Day(value, now.values.sum(), unpriced, older, fromPrices, value - valueThen - fromPrices)
        }
    }

    private fun compare(model: Model, days: Map<String, Day>, step: Int) {
        val given = days.mapKeys { LocalDate.parse(it.key.substringAfterLast(' ')) }.toSortedMap()
        // Far enough back to have every day there is.
        val all = calculate(model, LocalDate.parse("2030-05-01"))
        val firstPriced = all.entries.firstOrNull { it.value.copies > it.value.unpriced }?.key
        if (given.isEmpty()) {
            assertThat(firstPriced).describedAs("step $step: there are days with a price").isNull()
            return
        }
        // The server may begin earlier: a day that was given out stays.
        val begin = given.firstKey()
        if (firstPriced != null) assertThat(begin).describedAs("step $step: first day").isBeforeOrEqualTo(firstPriced)
        val expected = all.filterKeys { it >= begin }.mapValues { (on, it) -> if (on == begin) it.copy(fromPrices = null, fromCards = null) else it }
        assertThat(given).describedAs("step $step").containsExactlyInAnyOrderEntriesOf(expected)
    }

    @Test
    fun `days worked out bit by bit are the same as a calculation of its own`() {
        val random = Random(2030)
        val model = Model()
        val anna = phone()
        val versions = listOf("normal", "reverse")
        val now = server.clock.millis()
        val start = LocalDate.parse("2030-05-24")
        val tomorrow = LocalDate.parse("2030-06-16")
        var cursor: String? = null
        val kept = HashMap<String, Day>()

        fun moment() = now - random.nextLong(-86_400_000L, 22 * 86_400_000L)

        fun deliver(step: Int) {
            val frontier = minOf(tomorrow, start.plusDays(step / 12L))
            val on = if (random.nextInt(3) == 0) frontier else start.plusDays(random.nextLong(0, frontier.toEpochDay() - start.toEpochDay() + 1))
            val series = listOf(1 to "normal", 1 to "reverse", 2 to "normal", 2 to "reverse").shuffled(random).take(random.nextInt(1, 5))
            val lines = series.map { (card, version) ->
                val old = model.prices[card to version]?.get(on)
                val amount = when (random.nextInt(10)) {
                    0 -> null
                    1, 2 -> old
                    else -> random.nextLong(0, 1000)
                }
                model.prices.getOrPut(card to version) { TreeMap() }[on] = amount
                // Now and then only the lowest offer.
                val low = random.nextInt(8) == 0
                price("en/moss-$card", amount.takeUnless { low }, version = version, low = amount.takeIf { low })
            }
            model.newest = maxOf(on, model.newest ?: on)
            sync.prices(on.toString(), *lines.toTypedArray())
        }

        fun change() {
            val kind = if (model.copies.isEmpty()) 0 else random.nextInt(10)
            val copy = model.copies.randomOrNull(random)
            when {
                kind < 4 -> {
                    val at = moment()
                    val added = Copy(newId(), random.nextInt(1, 3), minOf(at, now), versions.random(random))
                    model.copies += added
                    anna.does(have(at, card = added.card, version = added.version, copy = added.id))
                }
                kind < 6 -> {
                    val at = moment()
                    if (copy!!.removedAt == null) copy.removedAt = minOf(at, now)
                    anna.does(gone(copy.id, at))
                }
                kind < 7 -> {
                    copy!!.removedAt = null
                    anna.does(restore(copy.id))
                }
                else -> {
                    val at = if (random.nextInt(4) == 0) null else moment()
                    val version = versions.random(random)
                    if (version != copy!!.version) {
                        val from = maxOf(minOf(at ?: now, now), copy.before.lastOrNull()?.first ?: copy.addedAt)
                        copy.before += from to copy.version
                        copy.version = version
                    }
                    anna.does(altered(copy.id, at, version = version))
                }
            }
        }

        fun check(step: Int) {
            val news = news(anna, cursor)
            cursor = news.cursor
            kept.putAll(news.byName)
            val days = news(anna).byName
            // What came bit by bit through the cursor is all there is: no day is missing, and none has gone.
            assertThat(kept).describedAs("step $step").isEqualTo(days)
            compare(model, days, step)
        }

        for (step in 1..300) {
            if (random.nextInt(10) < 3) deliver(step) else change()
            if (step % 20 == 0 || random.nextInt(25) == 0) check(step)
        }
        check(300)
        assertThat(kept.size).isGreaterThan(14)

        server.recalculate()

        val after = news(anna, cursor)
        assertThat(after.days).isEmpty()
        assertThat(after.cursor).isEqualTo(cursor)
    }

    @Test
    fun `changes and deliveries at the same time give the same days as working everything out again`() {
        val writers = 4
        val rounds = 12
        sync.daily(1)
        val pool = Executors.newFixedThreadPool(writers + 1)
        try {
            val writing = List(writers) { number ->
                val phone = phone(device = "writer$number")
                pool.submit {
                    val random = Random(number)
                    repeat(rounds) {
                        val day = random.nextInt(2, 14)
                        val kept = have(at(day), card = random.nextInt(1, 3))
                        val removed = have(at(day), card = random.nextInt(1, 3))
                        phone.does(kept, removed)
                        phone.does(gone(removed.copyId, at(day + 1)), altered(kept.copyId, at(day + 1), version = "reverse"))
                    }
                }
            }
            val delivering = pool.submit {
                for (day in (2..15) + (2..15).reversed()) {
                    sync.prices(june(day), price("en/moss-1", 100L + day), price("en/moss-1", 300, version = "reverse"), price("en/moss-2", 10L * day))
                    sync.prices(june(day), price("en/moss-2", 10L * day + 1))
                }
            }
            (writing + delivering).forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
        val anna = phone(device = "check")
        val news = news(anna)
        assertThat(news.june[15]!!.copies).isEqualTo(writers * rounds)

        server.recalculate()

        val after = news(anna, news.cursor)
        assertThat(after.days).isEmpty()
        assertThat(news(anna).byName).isEqualTo(news.byName)
    }
}
