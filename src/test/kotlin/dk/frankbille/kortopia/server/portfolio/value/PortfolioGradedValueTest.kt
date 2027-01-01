package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.portfolio.Day
import dk.frankbille.kortopia.server.portfolio.NOT_GRADED
import dk.frankbille.kortopia.server.portfolio.News
import dk.frankbille.kortopia.server.portfolio.Part
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.altered
import dk.frankbille.kortopia.server.portfolio.at
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.daily
import dk.frankbille.kortopia.server.portfolio.does
import dk.frankbille.kortopia.server.portfolio.first
import dk.frankbille.kortopia.server.portfolio.firstPart
import dk.frankbille.kortopia.server.portfolio.gone
import dk.frankbille.kortopia.server.portfolio.graded
import dk.frankbille.kortopia.server.portfolio.gradedNews
import dk.frankbille.kortopia.server.portfolio.gradedPrice
import dk.frankbille.kortopia.server.portfolio.gradedPrices
import dk.frankbille.kortopia.server.portfolio.have
import dk.frankbille.kortopia.server.portfolio.june
import dk.frankbille.kortopia.server.portfolio.juneParts
import dk.frankbille.kortopia.server.portfolio.news
import dk.frankbille.kortopia.server.portfolio.parts
import dk.frankbille.kortopia.server.portfolio.restore
import dk.frankbille.kortopia.server.portfolio.withCards
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

private const val SLABS = "slabsales USD"

/** The value of each day with `graded=true`, and that nothing changes without it. Today is 2030-06-15. */
class PortfolioGradedValueTest {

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

    private fun gradedNews(cursor: String? = null) = server.gradedNews(phone.client, cursor)

    private fun graded(
        day: Int,
        vararg lines: Map<String, Any?>,
        source: String = "slabsales",
        currency: String = "USD",
    ) = server.gradedPrices(june(day), *lines, source = source, currency = currency)

    private fun slabs(part: Part) = listOf(SLABS to part)

    private fun assertBothTheSame(news: News = news()) {
        val gradedNews = gradedNews()
        assertThat(gradedNews.byName).isEqualTo(news.byName)
        assertThat(gradedNews.days).allSatisfy { assertThat(it.parts()).isEmpty() }
    }

    @Nested
    inner class Numbers {

        @Test
        fun `a graded copy with a price of its own is in graded, in the currency of that price`() {
            sync.prices(june(12), price("en/moss-1", 100), price("en/moss-2", 30))
            sync.prices(june(13), price("en/moss-1", 100), price("en/moss-2", 30))
            graded(12, gradedPrice(1, 500))
            graded(12, gradedPrice(2, 400), source = "nordicslabs", currency = "DKK")
            phone.does(
                have(at(12), grading = graded()),
                have(at(12), grading = graded()),
                have(at(12), card = 2, grading = graded()),
                have(at(12)),
            )
            graded(13, gradedPrice(1, 550))

            assertThat(news().june).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to first(330, 4), 13 to Day(330, 4)),
            )
            assertThat(news().days).allSatisfy { assertThat(it.has("graded")).isFalse() }
            val both = gradedNews()
            assertThat(both.june).containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(100, 4), 13 to Day(100, 4)))
            assertThat(both.juneParts[12])
                .containsExactly("nordicslabs DKK" to firstPart(400), SLABS to firstPart(1000, 2))
            assertThat(both.juneParts[13])
                .containsExactly("nordicslabs DKK" to Part(400), SLABS to Part(1100, 2, fromPrices = 100))
        }

        @Test
        fun `without a price for its own company, grade and version a graded copy is as in the other view`() {
            sync.daily(12, 13)
            phone.does(have(at(12), grading = graded()))

            graded(
                12,
                gradedPrice(1, 900, grade = "10"),
                gradedPrice(1, 800, company = "cgc"),
                gradedPrice(1, 700, version = "reverse"),
                gradedPrice(2, 600),
            )

            assertThat(news().june).containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(100), 13 to Day(100)))
            assertBothTheSame()
        }

        @Test
        fun `the first graded price in the middle of the days leaves the days before as they are`() {
            sync.daily(10, 11, 12, 13, 14)
            phone.does(have(at(10), grading = graded()), have(at(10)))
            val cursor = news().cursor
            val gradedCursor = gradedNews().cursor

            graded(12, gradedPrice(1, 500))

            assertThat(news(cursor).days).isEmpty()
            val news = gradedNews(gradedCursor)
            assertThat(news.june).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to Day(100, 2, fromCards = -100), 13 to Day(100, 2), 14 to Day(100, 2)),
            )
            assertThat(news.juneParts).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to slabs(Part(500, fromCards = 500)), 13 to slabs(Part(500)), 14 to slabs(Part(500))),
            )
        }

        @Test
        fun `the last graded price counts until there is another, and without one the ordinary price is back`() {
            sync.daily(10, 11, 12, 13, 14, 15)
            phone.does(have(at(10), grading = graded()), have(at(10)))
            graded(10, gradedPrice(1, 500))
            graded(13, gradedPrice(1, 600))
            graded(14, gradedPrice(1, null))

            val news = gradedNews()
            assertThat(news.june).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    10 to first(100, 2),
                    11 to Day(100, 2),
                    12 to Day(100, 2),
                    13 to Day(100, 2),
                    14 to Day(200, 2, fromCards = 100),
                    15 to Day(200, 2),
                ),
            )
            assertThat(news.juneParts).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    10 to slabs(firstPart(500)),
                    11 to slabs(Part(500)),
                    12 to slabs(Part(500)),
                    13 to slabs(Part(600, fromPrices = 100)),
                    14 to slabs(Part(0, 0, fromCards = -600)),
                    15 to emptyList(),
                ),
            )
        }

        @Test
        fun `only a low price counts, and the condition of a graded copy doesn't`() {
            sync.daily(12)
            phone.does(have(at(12), condition = "poor", grading = graded()))

            graded(12, gradedPrice(1, null, low = 300))

            assertThat(gradedNews().june).containsExactlyEntriesOf(mapOf(12 to first(0)))
            assertThat(gradedNews().juneParts).containsExactlyEntriesOf(mapOf(12 to slabs(firstPart(300))))
            assertThat(news().june).containsExactlyEntriesOf(mapOf(12 to first(100)))
        }

        @Test
        fun `the first source by name counts, and the other when the first has none`() {
            sync.daily(12, 13, 14)
            phone.does(have(at(12), grading = graded()))
            graded(12, gradedPrice(1, 500))
            graded(12, gradedPrice(1, 400), source = "nordicslabs", currency = "DKK")
            graded(13, gradedPrice(1, null), source = "nordicslabs", currency = "DKK")
            graded(14, gradedPrice(1, 450), source = "nordicslabs", currency = "DKK")

            assertThat(gradedNews().juneParts).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    12 to listOf("nordicslabs DKK" to firstPart(400)),
                    13 to
                        listOf(
                            "nordicslabs DKK" to Part(0, 0, fromCards = -400),
                            SLABS to Part(500, fromCards = 500),
                        ),
                    14 to
                        listOf(
                            "nordicslabs DKK" to Part(450, fromCards = 450),
                            SLABS to Part(0, 0, fromCards = -500),
                        ),
                ),
            )
        }

        @Test
        fun `a graded price newer than the newest ordinary price adds no day`() {
            sync.daily(12)
            phone.does(have(at(12), grading = graded()))
            val cursor = gradedNews().cursor

            graded(14, gradedPrice(1, 500))

            assertThat(gradedNews(cursor).days).isEmpty()

            sync.daily(15)

            assertThat(gradedNews().juneParts).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    12 to emptyList(),
                    13 to emptyList(),
                    14 to slabs(Part(500, fromCards = 500)),
                    15 to slabs(Part(500)),
                ),
            )
        }

        @Test
        fun `a copy with only a graded price has days in the graded view, which begin earlier`() {
            sync.daily(12, 13, 14)
            phone.does(have(at(10), card = 3, grading = graded()))
            graded(13, gradedPrice(3, 500))

            assertThat(news().days).isEmpty()
            val before = gradedNews()
            assertThat(before.june).containsExactlyInAnyOrderEntriesOf(mapOf(13 to first(0), 14 to Day(0)))
            assertThat(before.juneParts).containsExactlyInAnyOrderEntriesOf(
                mapOf(13 to slabs(firstPart(500)), 14 to slabs(Part(500))),
            )

            sync.prices(june(14), price("en/moss-3", 70))

            assertThat(news().june).containsExactlyEntriesOf(mapOf(14 to first(70)))
            assertThat(gradedNews().june).containsExactlyInAnyOrderEntriesOf(mapOf(13 to first(0), 14 to Day(0)))
        }

        @Test
        fun `a copy without an ordinary price is unpriced only without its graded price`() {
            sync.daily(12)
            phone.does(have(at(12)), have(at(12), card = 3, grading = graded()))

            graded(12, gradedPrice(3, 500))

            assertThat(news().june).containsExactlyEntriesOf(mapOf(12 to first(100, 2, unpriced = 1)))
            assertThat(gradedNews().june).containsExactlyEntriesOf(mapOf(12 to first(100, 2)))
        }

        @Test
        fun `the parts and the rest of each day add up to those of the day before and the changes`() {
            for (day in 5..14) sync.prices(june(day), price("en/moss-1", 100L + day), price("en/moss-2", 30L * day))
            val first = have(at(5), grading = graded())
            val second = have(at(6), grading = graded(grade = "10"))
            val third = have(at(7), card = 2)
            phone.does(first, second, third, have(at(8), grading = graded()), have(at(5), card = 2))
            phone.does(
                altered(third.copyId, at(9), grading = graded()),
                altered(first.copyId, at(10), grading = graded(company = "cgc")),
                gone(second.copyId, at(12)),
            )
            graded(6, gradedPrice(1, 500), gradedPrice(2, 800))
            graded(8, gradedPrice(1, 900, grade = "10"), gradedPrice(1, 520))
            graded(9, gradedPrice(1, 300, company = "cgc"), source = "nordicslabs", currency = "DKK")
            graded(11, gradedPrice(2, null), gradedPrice(1, 610))
            graded(13, gradedPrice(2, 850))

            for (news in listOf(news(), gradedNews())) {
                val days = news.days.sortedBy { it.get("day").asString() }
                assertThat(days).hasSize(10)
                for ((yesterday, today) in days.zipWithNext()) {
                    fun check(
                        value: Long,
                        before: Long,
                        fromPrices: Long,
                        fromCards: Long,
                    ) = assertThat(value).describedAs(today.toString()).isEqualTo(before + fromPrices + fromCards)
                    check(
                        today.get("value").asLong(),
                        yesterday.get("value").asLong(),
                        today.get("fromPrices").asLong(),
                        today.get("fromCards").asLong(),
                    )
                    if (today.has("graded")) {
                        val parts = today.parts().toMap()
                        val partsBefore = yesterday.parts().toMap()
                        for (source in parts.keys + partsBefore.keys) {
                            val part = parts[source] ?: Part(0, 0)
                            check(part.value, partsBefore[source]?.value ?: 0, part.fromPrices!!, part.fromCards!!)
                        }
                    }
                }
            }
        }
    }

    @Nested
    inner class ChangedCopies {

        @Test
        fun `graded, regraded, taken away, removed and brought back count from the right day`() {
            sync.daily(9, 10, 11, 12, 13, 14, 15)
            graded(9, gradedPrice(1, 500), gradedPrice(1, 900, grade = "10"))
            val add = have(at(8))
            phone.does(add)
            phone.does(
                altered(add.copyId, at(10), grading = graded()),
                altered(add.copyId, at(11), grading = graded(grade = "10")),
                altered(add.copyId, at(12), grading = NOT_GRADED),
                altered(add.copyId, at(13), grading = graded()),
                gone(add.copyId, at(14)),
            )

            assertThat(gradedNews().june).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    9 to first(100),
                    10 to Day(0, fromCards = -100),
                    11 to Day(0),
                    12 to Day(100, fromCards = 100),
                    13 to Day(0, fromCards = -100),
                    14 to Day(0, 0),
                    15 to Day(0, 0),
                ),
            )
            assertThat(gradedNews().juneParts).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    9 to emptyList(),
                    10 to slabs(Part(500, fromCards = 500)),
                    11 to slabs(Part(900, fromCards = 400)),
                    12 to slabs(Part(0, 0, fromCards = -900)),
                    13 to slabs(Part(500, fromCards = 500)),
                    14 to slabs(Part(0, 0, fromCards = -500)),
                    15 to emptyList(),
                ),
            )

            phone.does(restore(add.copyId))

            assertThat(gradedNews().juneParts)
                .containsEntry(14, slabs(Part(500)))
                .containsEntry(15, slabs(Part(500)))
        }

        @Test
        fun `another grade or company changes the days, and another number on the label doesn't`() {
            sync.daily(12, 13, 14)
            graded(12, gradedPrice(1, 500), gradedPrice(1, 900, grade = "10"), gradedPrice(1, 300, company = "cgc"))
            val add = have(at(12), grading = graded(number = "00000001"))
            phone.does(add)
            var cursor = gradedNews().cursor

            fun count() =
                server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM portfolio_copy_past", Int::class.java)

            fun marks() =
                server.jdbcTemplate.queryForObject("SELECT SUM(marks) FROM portfolio_value_work", Long::class.java)

            val marked = marks()
            phone.does(altered(add.copyId, at(13), grading = graded(number = "00000002")))
            assertThat(count()).isZero()
            assertThat(marks()).isEqualTo(marked)
            assertThat(gradedNews(cursor).days).isEmpty()

            phone.does(altered(add.copyId, at(13), grading = graded(grade = "10", number = "00000002")))
            assertThat(count()).isEqualTo(1)
            val regraded = gradedNews(cursor)
            assertThat(regraded.juneParts).containsExactlyInAnyOrderEntriesOf(
                mapOf(13 to slabs(Part(900, fromCards = 400)), 14 to slabs(Part(900))),
            )
            cursor = regraded.cursor

            phone.does(altered(add.copyId, at(14), grading = graded("cgc", "9")))
            assertThat(count()).isEqualTo(2)
            assertThat(gradedNews(cursor).juneParts)
                .containsExactlyEntriesOf(mapOf(14 to slabs(Part(300, fromCards = -600))))
        }
    }

    @Nested
    inner class Feeds {

        private fun ask(query: String) = phone.client.get("/portfolio/values?$query")

        @Test
        fun `an app that doesn't ask for graded prices gets the very same answers when they come, change and go`() {
            sync.daily(10, 11, 12, 13)
            phone.does(have(at(10), grading = graded()), have(at(11)), have(at(11), card = 3, grading = graded()))
            server.settled()
            val cursor = ask("")["cursor"].asString()
            val afterOne = ask("limit=1")["cursor"].asString()
            val queries = listOf("", "graded=false", "cursor=$cursor", "limit=1", "cursor=$afterOne")
            val before = queries.map { ask(it).text }

            for (lines in listOf(
                arrayOf(gradedPrice(1, 500), gradedPrice(3, 70)),
                arrayOf(gradedPrice(1, 600), gradedPrice(3, 80)),
                arrayOf(gradedPrice(1, null), gradedPrice(3, null)),
            )) {
                graded(10, *lines)
                server.settled()

                assertThat(queries.map { ask(it).text }).isEqualTo(before)
            }
        }

        @Test
        fun `a cursor is only good for the view it came from`() {
            sync.daily(12, 13)
            phone.does(have(at(12)))
            val cursor = news().cursor
            val gradedCursor = gradedNews().cursor

            assertThat(ask("graded=true&cursor=$cursor").status).isEqualTo(410)
            assertThat(ask("cursor=$gradedCursor").status).isEqualTo(410)
            assertThat(ask("graded=true&cursor=nonsense").status).isEqualTo(400)
        }

        @Test
        fun `pages of the graded view give every day once, and the same again tells nothing`() {
            sync.daily(10, 11, 12, 13)
            phone.does(have(at(10), grading = graded()))
            graded(11, gradedPrice(1, 500))

            val paged = server.gradedNews(phone.client, limit = 1)

            assertThat(paged.days).hasSize(4)
            assertThat(paged.days).containsExactlyInAnyOrderElementsOf(gradedNews().days)
            graded(11, gradedPrice(1, 500))
            assertThat(gradedNews(paged.cursor).days).isEmpty()
        }

        @Test
        fun `nobody gets the graded days of another`() {
            sync.daily(12, 13)
            graded(12, gradedPrice(1, 500))
            phone.does(have(at(12), grading = graded()))
            val cursor = gradedNews().cursor
            val bert = Phone(server.signedIn("bert"))

            assertThat(server.gradedNews(bert.client).days).isEmpty()
            assertThat(bert.client.get("/portfolio/values?graded=true&cursor=$cursor").status).isEqualTo(410)
            assertThat(server.anonymous().get("/portfolio/values?graded=true").status).isEqualTo(401)
        }
    }
}
