package dk.frankbille.kortopia.server.portfolio.move

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.exceptions.NotSignedInException
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.alter
import dk.frankbille.kortopia.server.portfolio.altered
import dk.frankbille.kortopia.server.portfolio.at
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.daily
import dk.frankbille.kortopia.server.portfolio.does
import dk.frankbille.kortopia.server.portfolio.entry
import dk.frankbille.kortopia.server.portfolio.gone
import dk.frankbille.kortopia.server.portfolio.graded
import dk.frankbille.kortopia.server.portfolio.have
import dk.frankbille.kortopia.server.portfolio.june
import dk.frankbille.kortopia.server.portfolio.newId
import dk.frankbille.kortopia.server.portfolio.news
import dk.frankbille.kortopia.server.portfolio.pebblit
import dk.frankbille.kortopia.server.portfolio.remove
import dk.frankbille.kortopia.server.portfolio.restore
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueMarkService
import dk.frankbille.kortopia.server.portfolio.withCards
import dk.frankbille.kortopia.server.session.ActingAdministrator
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.system.measureNanoTime

private const val ROUNDS = 10
private const val MANY = 40_000

/** What becomes of a portfolio that is moved to another user, and what the devices of both hear and may still do. */
class PortfolioMoveServiceTest {

    private val server = Server.shared

    @BeforeEach
    fun reset() = server.reset()

    private fun phone(
        user: String,
        device: String = "one",
    ) = Phone(server.signedIn(user, device))

    private fun id(user: String) = server.bean<UserService>().findUserByLogin(user)!!.id

    private fun administrator(client: Client = server.admin()): ActingAdministrator =
        server.bean<SessionService>().authenticate(client.key!!)!!

    private fun move(
        from: String,
        to: String,
        administrator: ActingAdministrator = administrator(),
    ) = server.bean<PortfolioMoveService>().movePortfolio(administrator, id(from), id(to))

    private fun rows(
        sql: String,
        vararg values: Any,
    ): List<Map<String, Any?>> = server.jdbcTemplate.queryForList(sql, *values)

    private fun number(
        sql: String,
        vararg values: Any,
    ): Long = server.jdbcTemplate.queryForObject(sql, Long::class.java, *values)!!

    private fun revision(user: String) = number("SELECT portfolio_rev FROM app_user WHERE id = ?", id(user))

    private fun past(user: String) =
        rows(
            "SELECT copy_id, until_at, version, condition, grading_company, grading_grade " +
                "FROM portfolio_copy_past WHERE user_id = ? ORDER BY copy_id, until_at",
            id(user),
        )

    /** The copies as the server sends them to a device that has none. */
    private fun sent(phone: Phone) =
        Phone(phone.client).send()["copies"].associate { it.get("id").asString() to it.toString() }

    /** Who has each copy now. */
    private fun owners(): Map<String, List<String>> =
        rows(
            "SELECT portfolio_copy.id, username FROM portfolio_copy JOIN app_user ON app_user.id = user_id " +
                "WHERE removed_at IS NULL ORDER BY username",
        ).groupBy({ it["id"] as String }, { it["username"] as String })

    private fun everything() =
        listOf(
            "SELECT * FROM portfolio_copy ORDER BY user_id, id",
            "SELECT * FROM portfolio_copy_past ORDER BY user_id, copy_id, until_at",
            "SELECT id, portfolio_rev FROM app_user ORDER BY id",
            "SELECT * FROM portfolio_value_work ORDER BY user_id",
        ).map { rows(it) }

    private fun removedIn(
        phone: Phone,
        vararg changes: Map<String, Any>,
    ): List<String> {
        val answer = phone.send(changes.toList())
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        assertThat(answer["refused"].toList()).isEmpty()
        val removed = answer["removed"].toList().map { it.asString() }
        phone.take(answer)
        return removed
    }

    @Nested
    inner class EverythingIsMoved {

        @Test
        fun `every copy is the other user's as it was, with its past, and also the removed ones`() {
            val annaOne = phone("anna", "one")
            val annaTwo = phone("anna", "two")
            val benOne = phone("ben", "one")
            val benTwo = phone("ben", "two")
            val plain = add()
            val changed = add(version = "reverse", condition = "mint", card = pebblit(2))
            val removed = add()
            annaOne.sync(plain, changed, removed)
            annaOne.sync(alter(changed.copyId, condition = "played"), remove(removed.copyId))
            annaTwo.sync()
            benOne.sync()
            benTwo.sync()
            val before = sent(annaOne)
            val pastBefore = past("anna")
            val removedAt = number("SELECT removed_at FROM portfolio_copy WHERE id = ?", removed.copyId)
            assertThat(before.keys).containsExactlyInAnyOrder(plain.copyId, changed.copyId)
            assertThat(before.getValue(changed.copyId)).contains("\"played\"", "\"reverse\"", "addedAt")
            assertThat(pastBefore).isNotEmpty()

            move("anna", "ben")

            assertThat(sent(benOne)).isEqualTo(before)
            assertThat(past("ben")).isEqualTo(pastBefore)
            assertThat(past("anna")).isEmpty()
            assertThat(
                number(
                    "SELECT removed_at FROM portfolio_copy WHERE user_id = ? AND id = ?",
                    id("ben"),
                    removed.copyId,
                ),
            ).isEqualTo(removedAt)
            assertThat(annaOne.fresh()).isEmpty()
            // With the cursors they had: nothing is refused, and nobody has to start over.
            for (device in listOf(annaOne, annaTwo)) {
                assertThat(device.sync()).isEmpty()
                assertThat(device.copies).isEmpty()
            }
            for (device in listOf(benOne, benTwo)) {
                device.sync()
                assertThat(device.copies.keys).containsExactlyInAnyOrder(plain.copyId, changed.copyId)
                assertThat(device.copies.getValue(changed.copyId).condition).isEqualTo("played")
            }

            // It is a removed copy of ben's.
            assertThat(benOne.sync(restore(removed.copyId))).isEmpty()
            assertThat(benOne.copies).containsKey(removed.copyId)
        }
    }

    @Nested
    inner class GradedCopies {

        @Test
        fun `keep their grading, number and past gradings when they are moved, and when they are moved back`() {
            val anna = phone("anna")
            val ben = phone("ben")
            val copy = add(condition = "poor", grading = graded(number = "00000001"))
            val removed = add(grading = graded("tag", "10", "A0000001"))
            anna.sync(copy, removed)
            anna.sync(
                alter(copy.copyId, grading = graded(grade = "10", number = "00000001")),
                remove(removed.copyId),
            )
            val before = sent(anna)
            val pastBefore = past("anna")
            assertThat(pastBefore.map { it["grading_company"] to it["grading_grade"] }).containsExactly("psa" to "9")

            move("anna", "ben")

            assertThat(sent(ben)).isEqualTo(before)
            assertThat(past("ben")).isEqualTo(pastBefore)
            assertThat(ben.sync(restore(removed.copyId))).isEmpty()
            assertThat(ben.fresh().getValue(removed.copyId).grading)
                .isEqualTo(mapOf("company" to "tag", "grade" to "10", "number" to "A0000001"))

            // Anna's rows are still there, and get what ben has now. Later, so that it is a past of its own.
            server.clock.forward(Duration.ofHours(1))
            ben.sync(alter(copy.copyId, grading = graded("cgc", "9.5", "0000000001")))
            val bens = sent(ben)
            val pastBens = past("ben")
            assertThat(pastBens).hasSize(2)

            move("ben", "anna")

            assertThat(sent(anna)).isEqualTo(bens)
            assertThat(past("anna")).isEqualTo(pastBens)
            assertThat(anna.fresh().getValue(copy.copyId).grading)
                .isEqualTo(mapOf("company" to "cgc", "grade" to "9.5", "number" to "0000000001"))
        }
    }

    @Nested
    inner class ManyCopies {

        /** Copies that are only in the database, each with something it was before. */
        private fun fill(user: String) {
            server.jdbcTemplate.update(
                """INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition, added_at, removed_at, rev)
                   SELECT ?, 'filler-' || n, 'en/moss-1', '{}', '', '', 1, NULL, 0 FROM generate_series(1, $MANY) n""",
                id(user),
            )
            server.jdbcTemplate.update(
                """INSERT INTO portfolio_copy_past (user_id, copy_id, until_at, version, condition)
                   SELECT user_id, id, 2, '', 'mint' FROM portfolio_copy WHERE user_id = ?""",
                id(user),
            )
        }

        @Test
        fun `are moved quickly, also when the database doesn't know yet that the user has them`() {
            listOf("anna", "ben", "carl").forEach { phone(it) }
            fill("carl")
            server.jdbcTemplate.execute("ANALYZE portfolio_copy, portfolio_copy_past")
            fill("anna")

            // Each row compared with each other takes minutes.
            assertThat(Duration.ofNanos(measureNanoTime { move("anna", "ben") })).isLessThan(Duration.ofSeconds(20))
            assertThat(Duration.ofNanos(measureNanoTime { move("ben", "anna") })).isLessThan(Duration.ofSeconds(20))

            assertThat(past("anna")).hasSize(MANY)
            assertThat(past("ben")).isEmpty()
            server.settled()
        }
    }

    @Nested
    inner class TheValueOfEachDay {

        /** A card that stays, one that changes condition, and one that is removed on the 13th. */
        private fun annasHistory(anna: Phone) {
            val sync = server.withCards()
            sync.daily(10, 11, 12, 13, 14)
            for (day in 10..14) {
                sync.prices(june(day), price("en/moss-1", 100), price("en/moss-2", 40), price("en/moss-3", 7))
            }
            val changed = newId()
            val removed = newId()
            anna.does(
                have(at(10)),
                have(at(10), card = 2, copy = changed, condition = "mint"),
                have(at(11), card = 3, copy = removed),
            )
            anna.does(altered(changed, at(12), condition = "played"), gone(removed, at(13)))
        }

        @Test
        fun `the days go with the cards, and nothing is left of them for the one who had them`() {
            val anna = phone("anna")
            val ben = phone("ben")
            annasHistory(anna)
            val annas = server.news(anna.client)
            val bens = server.news(ben.client)

            move("anna", "ben")

            assertThat(annas.byName).isNotEmpty()
            assertThat(server.news(ben.client).byName).isEqualTo(annas.byName)
            assertThat(server.news(ben.client, bens.cursor).byName).isEqualTo(annas.byName)
            val left = server.news(anna.client).byName
            assertThat(left.values).allSatisfy {
                assertThat(it.value).isZero()
                assertThat(it.copies).isZero()
            }
            // What a device that had the old days ends up with.
            val merged = annas.byName + server.news(anna.client, annas.cursor).byName
            assertThat(merged.keys).isEqualTo(annas.byName.keys)
            assertThat(merged.values).allSatisfy {
                assertThat(it.value).isZero()
                assertThat(it.copies).isZero()
            }
        }

        @Test
        fun `a card the other had in those days and removed counts in none of them`() {
            val anna = phone("anna")
            val ben = phone("ben")
            annasHistory(anna)
            val own = newId()
            ben.does(have(at(9), card = 3, copy = own))
            ben.does(gone(own, at(13)))
            val annas = server.news(anna.client).byName
            assertThat(
                server
                    .news(ben.client)
                    .byName.values
                    .sumOf { it.value },
            ).isPositive()

            move("anna", "ben")

            val bens = server.news(ben.client).byName
            assertThat(bens.filterKeys { it in annas }.mapValues { it.value.value to it.value.copies })
                .isEqualTo(annas.mapValues { it.value.value to it.value.copies })
            assertThat(bens.filterKeys { it !in annas }.values).allSatisfy {
                assertThat(it.value).isZero()
                assertThat(it.copies).isZero()
            }
        }
    }

    @Nested
    inner class OfflineDevices {

        @Test
        fun `a waiting change, a removal and an undone trade do nothing to the cards that were moved`() {
            val online = phone("anna", "one")
            val offline = phone("anna", "two")
            val changed = add()
            val removed = add()
            val traded = add()
            online.sync(changed, removed, traded)
            offline.sync()
            online.sync(remove(traded.copyId))
            val ben = phone("ben")

            move("anna", "ben")
            ben.sync()
            assertThat(ben.copies.keys).containsExactlyInAnyOrder(changed.copyId, removed.copyId)

            val new = add()
            val refused =
                offline.sync(
                    alter(changed.copyId, condition = "played"),
                    remove(removed.copyId),
                    restore(traded.copyId),
                    new,
                )
            assertThat(refused).isEmpty()
            assertThat(offline.copies.keys).containsExactly(new.copyId)
            assertThat(online.fresh().keys).containsExactly(new.copyId)
            assertThat(ben.fresh()).isEqualTo(ben.copies)
        }

        @Test
        fun `sending everything again after an expired cursor brings none of the moved cards back`() {
            val device = phone("anna")
            val ben = phone("ben")
            val kept = add(condition = "mint")
            val changed = add()
            val removed = add()
            device.sync(kept, changed, removed)
            device.sync(remove(removed.copyId))
            val old = listOf(kept.copyId, changed.copyId, removed.copyId)
            move("anna", "ben")
            val bens = ben.fresh()
            val benRevision = revision("ben")
            assertThat(server.admin().post("/admin/expire-cursors").status).isEqualTo(204)
            assertThat(device.send().status).isEqualTo(410)

            device.cursor = null
            device.copies.clear()
            device.sync()
            val new = add()
            val answered = removedIn(device, *(old.map { add(it) } + new).toTypedArray())
            val restored = removedIn(device, *old.map { restore(it) }.toTypedArray())

            assertThat(answered).containsExactlyInAnyOrderElementsOf(old)
            assertThat(restored).containsExactlyInAnyOrderElementsOf(old)
            assertThat(device.copies.keys).containsExactly(new.copyId)
            assertThat(device.fresh().keys).containsExactly(new.copyId)
            assertThat(ben.fresh()).isEqualTo(bens)
            assertThat(revision("ben")).isEqualTo(benRevision)
        }

        @Test
        fun `one change alone to a moved card writes nothing, and the answer says that the card is gone`() {
            val device = phone("anna")
            phone("ben")
            val card = add()
            device.sync(card)
            move("anna", "ben")
            device.sync()
            val alone =
                listOf(
                    restore(card.copyId),
                    alter(card.copyId, condition = "played"),
                    remove(card.copyId),
                    add(card.copyId),
                )
            val before = rows("SELECT * FROM portfolio_copy ORDER BY user_id, id")
            val annaRevision = revision("anna")

            for (change in alone) {
                // The cursor is past the move: the removal wouldn't come again by itself.
                assertThat(removedIn(device)).isEmpty()
                assertThat(removedIn(device, change)).describedAs("$change").containsExactly(card.copyId)
                assertThat(device.copies).isEmpty()
            }

            assertThat(revision("anna")).isEqualTo(annaRevision)
            assertThat(rows("SELECT * FROM portfolio_copy ORDER BY user_id, id")).isEqualTo(before)
            assertThat(past("anna")).isEmpty()
            assertThat(past("ben")).isEmpty()
        }

        @Test
        fun `cards the other user scanned offline are added beside the moved ones`() {
            val anna = phone("anna")
            val ben = phone("ben")
            val moved = add()
            anna.sync(moved)
            ben.sync()
            val scanned = listOf(add(), add())

            move("anna", "ben")

            assertThat(ben.sync(*scanned.toTypedArray())).isEmpty()
            assertThat(ben.copies.keys)
                .containsExactlyInAnyOrder(moved.copyId, scanned[0].copyId, scanned[1].copyId)
            assertThat(ben.fresh()).isEqualTo(ben.copies)
        }

        @Test
        fun `a trade the other user undoes after the move gives them their card again`() {
            val anna = phone("anna")
            val ben = phone("ben")
            val moved = add()
            anna.sync(moved)
            val traded = add(condition = "mint")
            ben.sync(traded)
            ben.sync(remove(traded.copyId))

            move("anna", "ben")

            assertThat(ben.sync(restore(traded.copyId))).isEmpty()
            assertThat(ben.copies.keys).containsExactlyInAnyOrder(moved.copyId, traded.copyId)
            assertThat(ben.fresh()).isEqualTo(ben.copies)
        }

        @Test
        fun `moved, moved back and moved again, exactly one user has each card`() {
            val annaOnline = phone("anna", "one")
            val annaOffline = phone("anna", "two")
            val benOnline = phone("ben", "one")
            val benOffline = phone("ben", "two")
            val first = add()
            val second = add()
            val both = listOf(first.copyId, second.copyId)
            annaOnline.sync(first, second)
            annaOffline.sync()

            fun assertOnlyWith(user: String) {
                assertThat(owners()).isEqualTo(both.associateWith { listOf(user) })
            }

            fun countRows() = number("SELECT COUNT(*) FROM portfolio_copy")

            move("anna", "ben")
            assertOnlyWith("ben")
            benOffline.sync()
            assertThat(benOffline.copies.keys).containsExactlyInAnyOrderElementsOf(both)

            move("ben", "anna")
            assertOnlyWith("anna")
            val count = countRows()
            // Waiting since before the first move: the card is anna's again, so it counts.
            assertThat(annaOffline.sync(alter(first.copyId, condition = "played"))).isEmpty()
            assertThat(annaOffline.copies.keys).containsExactlyInAnyOrderElementsOf(both)
            assertThat(annaOffline.copies.getValue(first.copyId).condition).isEqualTo("played")
            assertThat(removedIn(benOffline, alter(first.copyId, condition = "poor"))).contains(first.copyId)

            move("anna", "ben")
            assertOnlyWith("ben")
            assertThat(countRows()).isEqualTo(count)
            assertThat(past("ben").map { it["copy_id"] }).containsExactly(first.copyId)
            assertThat(past("anna")).isEmpty()
            for (device in listOf(annaOnline, annaOffline)) {
                assertThat(device.sync()).isEmpty()
                assertThat(device.copies).isEmpty()
            }
            for (device in listOf(benOnline, benOffline)) {
                assertThat(device.sync()).isEmpty()
                assertThat(device.copies.keys).containsExactlyInAnyOrderElementsOf(both)
                assertThat(device.copies.getValue(first.copyId).condition).isEqualTo("played")
            }
        }

        @Test
        fun `importing again what was imported before the move adds nothing`() {
            val anna = phone("anna")
            val ben = phone("ben")
            val body = mapOf("entries" to listOf(entry(quantity = 2), entry(card = pebblit(2))))
            assertThat(anna.client.post("/portfolio/import", body)["added"].asInt()).isEqualTo(3)
            move("anna", "ben")

            val again = anna.client.post("/portfolio/import", body)

            assertThat(again.status).describedAs(again.text).isEqualTo(200)
            assertThat(again["added"].asInt()).isZero()
            assertThat(again["known"].asInt()).isEqualTo(3)
            assertThat(anna.fresh()).isEmpty()
            assertThat(ben.fresh()).hasSize(3)
        }

        @Test
        fun `a past that an older server wrote for a moved card doesn't stop it from being moved back`() {
            val anna = phone("anna")
            phone("ben")
            val card = add(condition = "mint")
            anna.sync(card)
            anna.sync(alter(card.copyId, condition = "played"))
            move("anna", "ben")
            server.jdbcTemplate.update(
                "INSERT INTO portfolio_copy_past (user_id, copy_id, until_at, version, condition) " +
                    "SELECT ?, copy_id, until_at, version, 'poor' FROM portfolio_copy_past WHERE user_id = ?",
                id("anna"),
                id("ben"),
            )
            val bens = past("ben")

            move("ben", "anna")

            assertThat(past("anna")).isEqualTo(bens)
            assertThat(past("ben")).isEmpty()
            assertThat(anna.fresh().keys).containsExactly(card.copyId)
        }
    }

    @Nested
    inner class NotPossible {

        private fun assertRefused(
            from: String,
            to: String,
        ) {
            val before = everything()
            val actions = number("SELECT COUNT(*) FROM administrator_action")

            assertThatThrownBy { move(from, to) }.isInstanceOf(PortfolioNotMovedException::class.java)

            assertThat(everything()).isEqualTo(before)
            assertThat(number("SELECT COUNT(*) FROM administrator_action")).isEqualTo(actions)
        }

        /** Copies that are only in the database, as so many take long to send. */
        private fun fill(
            user: String,
            copies: Int,
        ) {
            server.jdbcTemplate.update(
                """WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $copies)
                   INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition,
                       added_at, removed_at, rev)
                   SELECT ?, 'filler-' || CAST(i AS TEXT), 'en/moss-1', '{}', '', '', 1, NULL, 0 FROM n""",
                id(user),
            )
        }

        @Test
        fun `not to the same user, not without cards, and not to somebody who has cards`() {
            phone("anna").sync(add())
            phone("ben").sync(add())
            phone("carl")

            assertRefused("anna", "anna")
            assertRefused("carl", "anna")
            assertRefused("anna", "ben")
        }

        @Test
        fun `to somebody who only has removed cards`() {
            val anna = phone("anna")
            val ben = phone("ben")
            val moved = add()
            anna.sync(moved)
            val removed = add()
            ben.sync(removed, remove(removed.copyId))

            move("anna", "ben")

            assertThat(ben.fresh().keys).containsExactly(moved.copyId)
        }

        @Test
        fun `not when the two have more copies together than a portfolio can have`() {
            phone("anna").sync(add())
            val ben = phone("ben")
            val one = add()
            val two = add()
            ben.sync(one, two, remove(one.copyId), remove(two.copyId))
            // One and 199998 of anna's, and two that ben has removed.
            fill("anna", 199_998)

            assertRefused("anna", "ben")

            server.jdbcTemplate.update("DELETE FROM portfolio_copy WHERE id = ?", one.copyId)
            move("anna", "ben")
            assertThat(number("SELECT COUNT(*) FROM portfolio_copy WHERE user_id = ?", id("ben"))).isEqualTo(200_000)
            server.settled()
        }

        @Test
        fun `after a full portfolio is moved away, a card can be added`() {
            val anna = phone("anna")
            anna.sync(add())
            phone("ben")
            fill("anna", 199_999)
            assertThat(anna.send(listOf(add()))["refused"].toList().map { it.get("code").asString() })
                .containsExactly("too_many")

            move("anna", "ben")

            val new = add()
            val device = Phone(anna.client)
            assertThat(device.sync(new)).isEmpty()
            assertThat(device.copies.keys).containsExactly(new.copyId)
            val imported = anna.client.post("/portfolio/import", mapOf("entries" to listOf(entry())))
            assertThat(imported["added"].asInt()).describedAs(imported.text).isOne()
            server.settled()
        }

        @Test
        fun `when the record of it can't be written, nothing at all is changed`() {
            val anna = phone("anna")
            val card = add(condition = "mint")
            val removed = add()
            anna.sync(card, removed)
            anna.sync(alter(card.copyId, condition = "played"), remove(removed.copyId))
            val ben = phone("ben")
            val bens = add()
            ben.sync(bens, remove(bens.copyId))
            server.settled()
            val before = everything()

            server.jdbcTemplate.execute(
                "ALTER TABLE administrator_action ADD CONSTRAINT no_moves CHECK (what <> 'PORTFOLIO_MOVED')",
            )
            try {
                assertThatThrownBy { move("anna", "ben") }.hasStackTraceContaining("no_moves")
            } finally {
                server.jdbcTemplate.execute("ALTER TABLE administrator_action DROP CONSTRAINT no_moves")
            }

            assertThat(everything()).isEqualTo(before)
            assertThat(anna.fresh().keys).containsExactly(card.copyId)
        }

        @Test
        fun `somebody who no longer is an administrator can't move anything`() {
            phone("anna").sync(add())
            phone("ben")
            val carl = server.createUser("carl", isAdministrator = true)
            val administrator = administrator(server.signedIn("carl"))
            server.changeUser(carl.id, ChangeUserInput(administrator = false))
            val before = everything()

            assertThatThrownBy { move("anna", "ben", administrator) }.isInstanceOf(NotSignedInException::class.java)

            assertThat(everything()).isEqualTo(before)
        }

        @Test
        fun `the list of what administrators did says who got how many cards from whom`() {
            val anna = phone("anna")
            anna.sync(add(), add(), add())
            phone("ben")
            val one = phone("carl")
            one.sync(add())
            phone("dora")

            move("anna", "ben")
            move("carl", "dora")

            assertThat(rows("SELECT what, about FROM administrator_action ORDER BY number").map { it.values.toList() })
                .containsExactly(
                    listOf("PORTFOLIO_MOVED", "anna to ben, 3 cards"),
                    listOf("PORTFOLIO_MOVED", "carl to dora, 1 card"),
                )
        }
    }

    @Nested
    inner class AtTheSameTime {

        private val threads = Executors.newCachedThreadPool()

        private fun <T> start(work: () -> T): Future<T> = threads.submit<T> { work() }

        private fun <T> Future<T>.result(): T = get(60, TimeUnit.SECONDS)

        /** Why it was refused, or null when it was done. */
        private fun together(vararg moves: Pair<String, String>): List<Throwable?> {
            val administrator = administrator()
            val barrier = CyclicBarrier(moves.size)
            return moves
                .map { (from, to) ->
                    start {
                        barrier.await()
                        runCatching { move(from, to, administrator) }.exceptionOrNull()
                    }
                }.map { it.result() }
        }

        @Test
        fun `of two moves of the same cards to two users, one is done`() {
            repeat(ROUNDS) { round ->
                val (from, one, two) = listOf("anna-$round", "ben-$round", "carl-$round")
                val card = add()
                phone(from).sync(card)
                phone(one)
                phone(two)

                val refusals = together(from to one, from to two)

                assertThat(refusals.filterNotNull())
                    .singleElement()
                    .isInstanceOf(PortfolioNotMovedException::class.java)
                val owner = if (refusals.first() == null) one else two
                assertThat(owners()[card.copyId]).containsExactly(owner)
            }
        }

        @Test
        fun `a move and a move the other way don't wait for each other`() {
            repeat(ROUNDS) { round ->
                val (from, to) = listOf("anna-$round", "ben-$round")
                val card = add()
                phone(from).sync(card)
                phone(to)

                val (there, back) = together(from to to, to to from)

                // The way back is refused if it comes first, and moves the card home again if it comes last.
                assertThat(there).isNull()
                if (back != null) {
                    assertThat(back).isInstanceOf(PortfolioNotMovedException::class.java)
                }
                assertThat(owners()[card.copyId]).containsExactly(if (back == null) from else to)
            }
        }

        @Test
        fun `every card sent while its owner's portfolio is moved ends up with exactly one user`() {
            repeat(ROUNDS) { round ->
                val (from, to) = listOf("anna-$round", "ben-$round")
                val first = add()
                phone(from).sync(first)
                val receiver = phone(to)
                val administrator = administrator()
                val underWay = CountDownLatch(1)
                val moved = CountDownLatch(1)

                fun sending(
                    device: Phone,
                    started: CountDownLatch,
                    after: CountDownLatch? = null,
                ) = start {
                    after?.await()
                    val ids = mutableListOf<String>()
                    var sinceTheMove = 0
                    while (sinceTheMove < 3) {
                        if (moved.count == 0L) sinceTheMove++
                        val card = add()
                        assertThat(device.sync(card)).isEmpty()
                        ids += card.copyId
                        if (ids.size == 5) started.countDown()
                        check(ids.size < 2000) { "The move never ended" }
                    }
                    ids
                }

                // In every other round the receiver has nothing until the move is over, so that it is done.
                val receiverWaits = round % 2 == 0
                val senders =
                    listOf(
                        sending(phone(from, "two"), underWay),
                        sending(phone(from, "three"), underWay),
                        sending(receiver, CountDownLatch(1), if (receiverWaits) moved else underWay),
                    )
                assertThat(underWay.await(60, TimeUnit.SECONDS)).isTrue()
                val refusal = runCatching { move(from, to, administrator) }.exceptionOrNull()
                moved.countDown()
                val ids = senders.flatMap { it.result() } + first.copyId

                if (receiverWaits) {
                    assertThat(refusal).isNull()
                } else if (refusal != null) {
                    assertThat(refusal).isInstanceOf(PortfolioNotMovedException::class.java)
                }
                val owners = owners()
                assertThat(owners.filterValues { it.size != 1 }).isEmpty()
                assertThat(owners.keys).containsAll(ids)
                if (refusal == null) {
                    assertThat(owners[first.copyId]).containsExactly(to)
                }
            }
        }

        private fun waitForALock() {
            val until = System.nanoTime() + Duration.ofSeconds(10).toNanos()
            // On a connection of its own: within a transaction the database shows the same answer every time.
            while (
                start {
                    number(
                        "SELECT COUNT(*) FROM pg_stat_activity " +
                            "WHERE datname = current_database() AND wait_event_type = 'Lock'",
                    )
                }.result() == 0L
            ) {
                check(System.nanoTime() < until) { "Nobody waits for a lock" }
                Thread.sleep(10)
            }
        }

        @Test
        fun `a new day of prices waits for who marks two users, and neither waits for ever`() {
            phone("anna")
            phone("ben")
            val (lower, higher) = listOf(id("anna"), id("ben")).sorted()
            // The higher one first, so that an UPDATE in no particular order would take that row first.
            for (userId in listOf(higher, lower)) {
                server.jdbcTemplate.update(
                    "INSERT INTO portfolio_value_work (user_id, rev, from_day, marks) VALUES (?, 0, NULL, 0)",
                    userId,
                )
            }
            val marks = server.bean<PortfolioValueMarkService>()

            val prices =
                server.transaction.execute {
                    marks.markPortfolio(lower, 100)
                    val other = start { server.transaction.executeWithoutResult { marks.markNewDay(50) } }
                    waitForALock()
                    marks.markPortfolio(higher, 100)
                    other
                }
            prices.result()

            val work = rows("SELECT from_day, marks FROM portfolio_value_work")
            assertThat(work.map { it.values.map(Any?::toString) }).containsExactly(listOf("50", "2"), listOf("50", "2"))
        }
    }
}
