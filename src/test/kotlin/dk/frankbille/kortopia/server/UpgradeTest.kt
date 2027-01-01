package dk.frankbille.kortopia.server

import dk.frankbille.kortopia.server.backoffice.CatalogStatisticsService
import dk.frankbille.kortopia.server.backoffice.card.CardPageService
import dk.frankbille.kortopia.server.backoffice.card.SearchWords
import dk.frankbille.kortopia.server.card.index.CardIndexService
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.alter
import dk.frankbille.kortopia.server.rate.ExchangeRateScheduler
import dk.frankbille.kortopia.server.rate.FakeBank
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.tuple
import org.assertj.core.groups.Tuple
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.SqlTypeValue
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.sql.Types
import java.time.LocalDate
import javax.sql.DataSource

/** A database with data in it, as the version before left it, gets this version. Everything here is made up. */
class UpgradeTest {

    /** The day of the newest prices: the day before the clock of the tests. */
    private val newest = LocalDate.parse("2030-06-14").toEpochDay()

    private fun formatDay(offset: Int) = LocalDate.ofEpochDay(newest + offset).toString()

    private fun toNoon(offset: Int) = (newest + offset) * 86_400_000 + 36_000_000

    @Test
    fun `a database from the version before gets the value of each day, and nothing else changes`() {
        lateinit var before: Map<String, List<Map<String, Any?>>>
        val server =
            Server(
                prepare = { database ->
                    fillVersionOne(database)
                    before = readRows(JdbcTemplate(database))
                },
            )
        server.use {
            server.settled()
            assertThat(readRows(server.jdbcTemplate)).isEqualTo(before)

            val anna = server.signedIn("anna")
            val bo = server.signedIn("bo")
            // The third day has no prices, and removed copies count until the day they were removed.
            assertThat(readValues(anna)).containsExactly(
                tuple(formatDay(-4), 300L, 2, 0, null, null),
                tuple(formatDay(-3), 1420L, 3, 0, 20L, 1100L),
                tuple(formatDay(-2), 1420L, 3, 3, 0L, 0L),
                tuple(formatDay(-1), 1030L, 2, 0, -180L, -210L),
                tuple(formatDay(0), 1340L, 2, 0, 310L, 0L),
            )
            assertThat(readValues(bo)).containsExactly(
                tuple(formatDay(-1), 900L, 1, 0, null, null),
                tuple(formatDay(0), 1200L, 1, 0, 300L, 0L),
            )
            assertThat(readValues(server.admin())).isEmpty()

            val phone = Phone(anna)
            phone.sync()
            assertThat(phone.copies.keys).containsExactlyInAnyOrder(FIRST, SECOND)
            assertThat(phone.sync(add(card = describeMoss(1)) + ("at" to toNoon(0)))).isEmpty()
            server.settled()
            assertThat(readValues(anna).last()).isEqualTo(tuple(formatDay(0), 1480L, 3, 0, 310L, 140L))
            assertThat(phone.sync(alter(FIRST, version = "reverse"))).isEmpty()

            val sync = server.sync()
            sync.cards(card("en/moss-3"))
            sync.prices(
                formatDay(1),
                price("en/moss-1", 150),
                price("en/moss-1", 250, "reverse"),
                price("en/moss-2", 1300),
                price("en/moss-3", 500),
            )
            server.settled()
            // The changed copy is the reverse from today, and the days before stay.
            assertThat(readValues(anna).takeLast(2)).containsExactly(
                tuple(formatDay(0), 1480L, 3, 0, 310L, 140L),
                tuple(formatDay(1), 1700L, 3, 0, 110L, 110L),
            )
            assertThat(readValues(bo).last()).isEqualTo(tuple(formatDay(1), 1300L, 1, 0, 100L, 0L))
        }
    }

    @Test
    fun `somebody who signs in with a provider stays signed in, also when a group begins to decide`() {
        val key = Keys.create(Keys.SESSION_PREFIX)
        val now = TestClock.START.toEpochMilli()

        fun fillWithSignedIn(created: Long): (DataSource) -> Unit =
            { database ->
                Flyway
                    .configure()
                    .dataSource(database)
                    .target("2")
                    .load()
                    .migrate()
                val jdbc = JdbcTemplate(database)
                for (name in listOf(Server.ADMIN, "mira")) {
                    jdbc.update(
                        "INSERT INTO app_user VALUES (?, ?, ?, NULL, NULL, ?, NULL, ?, ?, 0, 0)",
                        "id-$name",
                        name,
                        name,
                        false,
                        name == Server.ADMIN,
                        false,
                    )
                }
                jdbc.update(
                    "INSERT INTO identity VALUES ('i', 'id-mira', 'http://localhost:1', 'person-1', 'home', NULL, ?)",
                    created,
                )
                jdbc.update(
                    "INSERT INTO session VALUES ('s', 'id-mira', ?, NULL, 'iPhone', ?, ?, ?)",
                    Keys.hash(key),
                    created,
                    created,
                    now + 86_400_000L * 150,
                )
                jdbc.update(
                    "INSERT INTO oidc_attempt (state_hash, provider, nonce, verifier, browser_hash, " +
                        "app_challenge, app_state, expires_at) " +
                        "VALUES ('a', 'home', 'n', 'v', 'b', 'c', 's', ?)",
                    now + 1000,
                )
            }
        val provider =
            arrayOf(
                "--kortopia.public-url=http://localhost:1",
                "--kortopia.oidc.home.issuer=http://localhost:1",
                "--kortopia.oidc.home.client-id=x",
            )
        val groups =
            provider + arrayOf("--kortopia.oidc.home.users-group=users", "--kortopia.oidc.home.admins-group=admins")
        val day = 86_400_000L
        for ((settings, created, status) in listOf(
            Triple(provider, now - 100 * day, 200),
            Triple(groups, now - 2 * day, 200),
            Triple(groups, now - 100 * day, 401),
        )) {
            Server(*settings, prepare = fillWithSignedIn(created)).use {
                val me = Client(it, key).get("/me")
                assertThat(me.status).isEqualTo(status)
                if (status == 200) assertThat(me["id"].asString()).isEqualTo("id-mira")
            }
        }
    }

    @Test
    fun `a database from the version before gets exchange rates, and nothing else changes`(): Unit =
        FakeBank().use { bank ->
            lateinit var before: Map<String, List<String>>
            val server =
                Server(
                    "--kortopia.exchange-rates=true",
                    "--kortopia.exchange-rates-url=${bank.url}",
                    prepare = { database ->
                        fillVersionTwo(database)
                        before = readEverything(JdbcTemplate(database))
                    },
                )
            server.use {
                server.settled()
                assertThat(readEverything(server.jdbcTemplate)).isEqualTo(before)
                assertThat(before.filterValues { it.isEmpty() }.keys)
                    .containsExactlyInAnyOrder("card_image", "session", "identity", "oidc_attempt", "sync_key")

                val anna = server.signedIn("anna")
                assertThat(anna.get("/rates")["code"].asString()).isEqualTo("no_rates")
                assertThat(readValues(anna).last()).isEqualTo(tuple(formatDay(0), 1340L, 2, 0, 310L, 0L))

                bank.publish("2030-06-14")
                server.bean<ExchangeRateScheduler>().fetchWhenExpected()
                assertThat(anna.get("/rates")["day"].asString()).isEqualTo("2030-06-14")
            }
        }

    /** Numbers 1, 2 and 4 are what the server that is in use has. There is no number 3. */
    @Test
    fun `a database that has the exchange rates already gets the groups, and nothing else changes`() {
        val key = Keys.create(Keys.SESSION_PREFIX)
        val now = TestClock.START.toEpochMilli()
        lateinit var before: Map<String, List<String>>
        val server =
            Server(
                "--kortopia.public-url=http://localhost:1",
                "--kortopia.oidc.home.issuer=http://localhost:1",
                "--kortopia.oidc.home.client-id=x",
                "--kortopia.oidc.home.admins-group=admins",
                prepare = { database ->
                    fillVersionTwo(database)
                    Flyway
                        .configure()
                        .dataSource(database)
                        .target("4")
                        .load()
                        .migrate()
                    val jdbc = JdbcTemplate(database)
                    assertThat(readMigrations(jdbc)).containsExactly("1", "2", "4")
                    jdbc.update("INSERT INTO exchange_rate VALUES (?, ?)", newest, """{"DKK":8,"EUR":1,"USD":1.25}""")
                    jdbc.update(
                        "INSERT INTO identity VALUES ('i', 'id-anna', 'http://localhost:1', 'person-1', 'home', " +
                            "NULL, ?)",
                        now,
                    )
                    jdbc.update(
                        "INSERT INTO session VALUES ('s', 'id-anna', ?, NULL, 'iPhone', ?, ?, ?)",
                        Keys.hash(key),
                        now,
                        now,
                        now + 86_400_000L,
                    )
                    before = readEverything(jdbc)
                },
            )
        server.use {
            server.settled()
            assertThat(
                readMigrations(server.jdbcTemplate),
            ).containsExactly("1", "2", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16")
            assertThat(readEverything(server.jdbcTemplate)).isEqualTo(before)
            assertThat(before.filterValues { it.isEmpty() }.keys)
                .containsExactlyInAnyOrder("card_image", "oidc_attempt", "sync_key")
            assertThat(server.jdbcTemplate.queryForList("SELECT confirmed_at FROM identity", Long::class.java))
                .containsExactly(now)

            val anna = Client(server, key)
            val me = anna.get("/me")
            assertThat(me["id"].asString()).isEqualTo("id-anna")
            assertThat(me.json.has("picture")).describedAs("nobody has asked the provider yet").isFalse()
            assertThat(anna.get("/rates")["day"].asString()).isEqualTo("2030-06-14")
            assertThat(readValues(anna).last()).isEqualTo(tuple(formatDay(0), 1340L, 2, 0, 310L, 0L))
            val phone = Phone(anna)
            phone.sync()
            assertThat(phone.copies.keys).containsExactlyInAnyOrder(FIRST, SECOND)
            assertThat(phone.sync(add(card = describeMoss(1)))).isEmpty()
        }
    }

    @Test
    fun `cards that are there already can be searched for and counted, and the phones hear nothing of it`() {
        lateinit var before: Map<String, List<String>>
        val server =
            Server(
                prepare = { database ->
                    fillVersionTwo(database)
                    Flyway
                        .configure()
                        .dataSource(database)
                        .target("5")
                        .load()
                        .migrate()
                    val jdbc = JdbcTemplate(database)
                    assertThat(readMigrations(jdbc)).containsExactly("1", "2", "4", "5")
                    val sets =
                        (1..3).map {
                            arrayOf<Any>(
                                "ja/koke$it",
                                "ja",
                                """{"id":"ja/koke$it","name":"苔の谷","official":2000}""",
                                false,
                                1,
                                0,
                            )
                        }
                    jdbc.batchUpdate("INSERT INTO card_set VALUES (?, ?, ?, ?, ?, ?)", sets)
                    val cards =
                        (1..4500).map {
                            val id = "ja/koke${it % 3 + 1}-$it"
                            val number = (it / 3).toString().padStart(4, '0')
                            val body = """{"id":"$id","name":"ガラリ","names":{"fr":"Mousséon"},"number":"$number"}"""
                            arrayOf<Any?>(id, id.substringBefore('-'), "ja", it, body, "{}", null, null, it == 9, 1, 0)
                        }
                    jdbc.batchUpdate(
                        "INSERT INTO card VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        cards,
                        IntArray(11) { column ->
                            if (column == 6 || column == 7) {
                                Types.VARCHAR
                            } else {
                                SqlTypeValue.TYPE_UNKNOWN
                            }
                        },
                    )
                    before = readEverything(jdbc)
                },
            )
        server.use {
            val index = server.bean<CardIndexService>()
            val until = System.nanoTime() + 20_000_000_000
            while (!index.isReady) {
                check(System.nanoTime() < until) { "The index wasn't made" }.also { Thread.sleep(10) }
            }
            server.settled()
            assertThat(
                readMigrations(server.jdbcTemplate),
            ).containsExactly("1", "2", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16")
            assertThat(readEverything(server.jdbcTemplate)).isEqualTo(before)
            assertThat(index.check()).isZero()

            val cardPages = server.bean<CardPageService>()
            val catalog = server.bean<CatalogStatisticsService>()
            assertThat(cardPages.countCardsFound(SearchWords("mousseon"), null)).isEqualTo(4500)
            assertThat(cardPages.countCardsFound(SearchWords("mousseon 1200"), null)).isEqualTo(3)
            assertThat(cardPages.countCardsFound(SearchWords("pebblit"), "en")).isEqualTo(2)
            // Each number is once in a set. 0 isn't one of the printed numbers, and a removed card doesn't count.
            val sets = catalog.findSets("ja")
            assertThat(sets.map { it.counts.printed }).containsOnly(2000)
            assertThat(sets.sumOf { it.counts.found })
                .isEqualTo((1..4500).filter { it != 9 && it / 3 >= 1 }.size.toLong())
        }
    }

    @Test
    fun `a database from the version before gets the totals of all its days, and the phones hear nothing of it`() {
        lateinit var before: Map<String, List<String>>
        val server =
            Server(
                prepare = { database ->
                    fillVersionTwo(database)
                    Flyway
                        .configure()
                        .dataSource(database)
                        .target("6")
                        .load()
                        .migrate()
                    val jdbc = JdbcTemplate(database)
                    assertThat(readMigrations(jdbc)).containsExactly("1", "2", "4", "5", "6")
                    before = readEverything(jdbc)
                },
            )
        server.use {
            // The server looks for the days by itself after the start, and only then is there something to wait for.
            val until = System.nanoTime() + 10_000_000_000
            while (server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM price_day_work", Long::class.java) == 0L) {
                check(System.nanoTime() < until) { "The days weren't found" }
                Thread.sleep(10)
            }
            server.settled()
            assertThat(
                readMigrations(server.jdbcTemplate),
            ).containsExactly("1", "2", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16")
            assertThat(readEverything(server.jdbcTemplate)).isEqualTo(before)

            val totals =
                server.jdbcTemplate.query(
                    """SELECT day, prices, value, day_before, compared, rose, fell, from_prices FROM price_day
                   WHERE source = 'cardmarket' AND currency = 'EUR' AND language = 'en' ORDER BY day""",
                ) { row, _ ->
                    val dayBefore = row.getLong(4).takeUnless { row.wasNull() }
                    tuple(
                        row.getLong(1) - newest,
                        row.getLong(2),
                        row.getLong(3),
                        dayBefore?.minus(newest),
                        row.getLong(5),
                        row.getLong(6),
                        row.getLong(7),
                        row.getLong(8),
                    )
                }
            assertThat(totals).containsExactly(
                tuple(-4L, 3L, 1300L, null, 0L, 0L, 0L, 0L),
                tuple(-3L, 3L, 1420L, -4L, 3L, 3L, 0L, 120L),
                tuple(-1L, 3L, 1260L, -3L, 3L, 2L, 1L, -160L),
                tuple(0L, 3L, 1580L, -1L, 3L, 3L, 0L, 320L),
            )
            assertThat(server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM price_day", Long::class.java))
                .isEqualTo(4)
            assertThat(server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM price_jump", Long::class.java)).isZero()
        }
    }

    /**
     * What the server before this one leaves, with somebody signed in to the app and to the backoffice, and pictures
     * and keys.
     */
    @Test
    fun `a database that has the totals gets who was active and who are administrators, and nothing else changes`() {
        val now = TestClock.START.toEpochMilli()
        val key = Keys.create(Keys.SYNC_PREFIX)
        lateinit var before: Map<String, List<String>>
        lateinit var administrators: List<Map<String, Any?>>
        val server =
            Server(
                "--kortopia.public-url=http://localhost:1",
                "--kortopia.oidc.home.issuer=http://localhost:1",
                "--kortopia.oidc.home.client-id=x",
                "--kortopia.oidc.home.admins-group=admins",
                prepare = { database ->
                    fillVersionTwo(database)
                    Flyway
                        .configure()
                        .dataSource(database)
                        .target("7")
                        .load()
                        .migrate()
                    val jdbc = JdbcTemplate(database)
                    assertThat(readMigrations(jdbc)).containsExactly("1", "2", "4", "5", "6", "7")

                    fun insertSession(
                        id: String,
                        user: String,
                        usedAt: Long,
                    ) = jdbc.update(
                        "INSERT INTO session (id, user_id, key_hash, device, signed_in_at, last_used_at, " +
                            "expires_at) VALUES (?, ?, ?, 'iPhone', ?, ?, ?)",
                        id,
                        user,
                        Keys.hash(id),
                        usedAt,
                        usedAt,
                        now + 86_400_000L,
                    )
                    insertSession("s1", "id-anna", now - 5000)
                    insertSession("s2", "id-anna", now - 9000)
                    jdbc.update(
                        "INSERT INTO sync_key (id, key_hash, name, created_at) VALUES ('k', ?, 'nightly', ?)",
                        Keys.hash(key),
                        now,
                    )
                    for ((id, name, at) in listOf(
                        Triple("b1", "old name", now - 7000),
                        Triple("b2", "mira", now - 6000),
                    )) {
                        jdbc.update(
                            """INSERT INTO backoffice_session (id, key_hash, provider, issuer, subject,
                               admins_group, name, signed_in_at, expires_at)
                           VALUES (?, ?, 'home', 'http://localhost:1', 'person-1', 'admins', ?, ?, ?)""",
                            id,
                            Keys.hash(id),
                            name,
                            at,
                            now + 1000,
                        )
                    }
                    before = readEverything(jdbc)
                    administrators = jdbc.queryForList("SELECT * FROM backoffice_session ORDER BY id")
                },
            )
        server.use {
            server.settled()
            val jdbc = server.jdbcTemplate
            assertThat(
                readMigrations(jdbc),
            ).containsExactly("1", "2", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16")
            assertThat(readEverything(jdbc)).isEqualTo(before)
            assertThat(jdbc.queryForList("SELECT * FROM backoffice_session ORDER BY id")).isEqualTo(administrators)
            val activity =
                jdbc.query("SELECT user_id, at FROM user_activity") { row, _ -> row.getString(1) to row.getLong(2) }
            assertThat(activity).containsExactly("id-anna" to now - 5000)
            val administrators =
                jdbc.query(
                    "SELECT subject, name, signed_in_at FROM backoffice_administrator",
                ) { row, _ -> tuple(row.getString(1), row.getString(2), row.getLong(3)) }
            assertThat(administrators).containsExactly(tuple("person-1", "mira", now - 6000))
            // The key goes on working, and what it brings is remembered from now on.
            Client(server, key).cards(card("en/moss-3", "en/moss"))
            assertThat(jdbc.queryForObject("SELECT key_name FROM delivery", String::class.java)).isEqualTo("nightly")
        }
    }

    @Test
    fun `conditions that aren't on the scale become one that is or not set, and nothing is lost`() {
        val third = "00000000-0000-4000-8000-000000000003" // was removed
        lateinit var before: Map<String, List<String>>
        val server =
            Server(
                prepare = { database ->
                    fillVersionTwo(database)
                    Flyway
                        .configure()
                        .dataSource(database)
                        .target("8")
                        .load()
                        .migrate()
                    val jdbc = JdbcTemplate(database)

                    fun insertPast(
                        copy: String,
                        offset: Int,
                        condition: String,
                    ) = jdbc.update(
                        "INSERT INTO portfolio_copy_past VALUES ('id-anna', ?, ?, 'normal', ?)",
                        copy,
                        toNoon(offset),
                        condition,
                    )

                    fun setCondition(
                        copy: String,
                        condition: String,
                    ) = jdbc.update("UPDATE portfolio_copy SET condition = ? WHERE id = ?", condition, copy)
                    setCondition(FIRST, "Near Mint")
                    setCondition(SECOND, "a bit bent")
                    setCondition(third, "NM")
                    setCondition(BOS, "light-played")
                    insertPast(FIRST, -4, "mint")
                    insertPast(FIRST, -3, "LIGHT_PLAYED")
                    insertPast(FIRST, -2, "psa-10")
                    before = readEverything(jdbc)
                },
            )
        server.use {
            server.settled()
            val jdbc = server.jdbcTemplate
            assertThat(
                readMigrations(jdbc),
            ).containsExactly("1", "2", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16")
            assertThat(readConditions(jdbc)).containsExactly(
                tuple(FIRST, "near-mint", 3L),
                tuple(SECOND, "", 3L),
                tuple(third, "", 3L),
                tuple(BOS, "light-played", 1L),
            )
            val past =
                jdbc.queryForList(
                    "SELECT condition FROM portfolio_copy_past WHERE copy_id = ? ORDER BY until_at",
                    String::class.java,
                    FIRST,
                )
            assertThat(past).containsExactly("", "mint", "light-played", "")
            val replaced =
                jdbc.query(
                    "SELECT copy_id, until_at, was, became FROM portfolio_condition_replaced ORDER BY copy_id, until_at",
                ) { row, _ -> tuple(row.getString(1), row.getLong(2), row.getString(3), row.getString(4)) }
            assertThat(replaced).containsExactly(
                tuple(FIRST, 0L, "Near Mint", "near-mint"),
                tuple(FIRST, toNoon(-3), "LIGHT_PLAYED", "light-played"),
                tuple(FIRST, toNoon(-2), "psa-10", ""),
                tuple(SECOND, 0L, "a bit bent", ""),
                tuple(third, 0L, "NM", ""),
            )
            // Everything else is as it was: only the copies, their past and the users' last numbers were written, and the
            // days were worked out again.
            val written =
                setOf("portfolio_copy", "portfolio_copy_past", "app_user", "portfolio_value", "portfolio_value_work")
            assertThat(readEverything(jdbc) - written).isEqualTo(before - written)
            assertThat(jdbc.queryForList("SELECT portfolio_rev FROM app_user ORDER BY id", Long::class.java))
                .containsExactly(3, 1, 0)

            // A phone that had everything before the update hears of what it has to change, and nobody else does.
            val anna = Phone(server.signedIn("anna"))
            anna.cursor = server.bean<CursorService>().write("portfolio id-anna", Position.after(2))
            anna.sync()
            assertThat(
                anna.copies.mapValues { it.value.condition },
            ).isEqualTo(mapOf(FIRST to "near-mint", SECOND to ""))
            assertThat(anna.sync(alter(SECOND, condition = "poor"))).isEmpty()
            assertThat(anna.fresh().getValue(SECOND).condition).isEqualTo("poor")
            val bo = Phone(server.signedIn("bo"))
            bo.cursor = server.bean<CursorService>().write("portfolio id-bo", Position.after(1))
            bo.sync()
            assertThat(bo.copies).isEmpty()
        }
    }

    @Test
    fun `days from before conditions had a price are worked out again, and phones get those that became another`() {
        lateinit var before: Map<String, List<String>>
        val server =
            Server(
                prepare = { database ->
                    fillVersionTwo(database)
                    Flyway
                        .configure()
                        .dataSource(database)
                        .target("9")
                        .load()
                        .migrate()
                    val jdbc = JdbcTemplate(database)
                    // Good since the third day, and not set before that.
                    jdbc.update("UPDATE portfolio_copy SET condition = 'good' WHERE id = ?", FIRST)
                    jdbc.update(
                        "INSERT INTO portfolio_copy_past VALUES ('id-anna', ?, ?, 'normal', '')",
                        FIRST,
                        toNoon(-2),
                    )
                    before = readEverything(jdbc)
                },
            )
        server.use {
            server.settled()
            val jdbc = server.jdbcTemplate
            assertThat(readMigrations(jdbc).last()).isEqualTo("16")
            // Only the days, and that they were worked out.
            val written = setOf("portfolio_value", "portfolio_value_work")
            assertThat(readEverything(jdbc) - written).isEqualTo(before - written)

            // A phone that had all days gets the last three, and one whose copy has no condition gets nothing.
            val cursors = server.bean<CursorService>()
            val annas = cursors.write("values id-anna", Position.after(1))
            assertThat(readValues(server.signedIn("anna"), "?cursor=$annas")).containsExactly(
                // The card was 110, 130 and 140, and a good one is worth 83, 98 and 105.
                tuple(formatDay(-2), 1393L, 3, 3, 0L, -27L),
                tuple(formatDay(-1), 998L, 2, 0, -185L, -210L),
                tuple(formatDay(0), 1305L, 2, 0, 307L, 0L),
            )
            val bos = cursors.write("values id-bo", Position.after(1))
            assertThat(readValues(server.signedIn("bo"), "?cursor=$bos")).isEmpty()
        }
    }

    @Test
    fun `copies from before gradings are not graded, and no day is worked out again`() {
        lateinit var before: Map<String, List<String>>
        val server =
            Server(
                prepare = { database ->
                    fillVersionTwo(database)
                    Flyway
                        .configure()
                        .dataSource(database)
                        .target("12")
                        .load()
                        .migrate()
                    val jdbc = JdbcTemplate(database)
                    // As after the version before has worked out what earlier migrations marked.
                    jdbc.update("UPDATE portfolio_value_work SET from_day = NULL")
                    before = readEverything(jdbc)
                },
            )
        server.use {
            server.settled()
            val jdbc = server.jdbcTemplate
            assertThat(readMigrations(jdbc).last()).isEqualTo("16")
            assertThat(readEverything(jdbc)).isEqualTo(before)

            fun count(sql: String) = jdbc.queryForObject(sql, Int::class.java)

            assertThat(count("SELECT COUNT(*) FROM portfolio_copy")).isEqualTo(4)
            assertThat(count("SELECT COUNT(*) FROM portfolio_copy_past")).isEqualTo(1)
            assertThat(
                count(
                    "SELECT COUNT(*) FROM portfolio_copy " +
                        "WHERE COALESCE(grading_company, grading_grade, grading_number) IS NOT NULL",
                ),
            ).isZero()
            assertThat(
                count(
                    "SELECT COUNT(*) FROM portfolio_copy_past " +
                        "WHERE COALESCE(grading_company, grading_grade) IS NOT NULL",
                ),
            ).isZero()
            val anna = Phone(server.signedIn("anna"))
            anna.sync()
            assertThat(anna.copies.values).hasSize(2).allSatisfy { assertThat(it.grading).isNull() }
        }
    }

    @Test
    fun `days from before graded prices are there with graded=true too, with the same numbers`() {
        val server =
            Server(
                prepare = { database ->
                    fillVersionTwo(database)
                    Flyway
                        .configure()
                        .dataSource(database)
                        .target("15")
                        .load()
                        .migrate()
                    // Nothing is left to work out, so what is there comes from the migration.
                    JdbcTemplate(database).update("UPDATE portfolio_value_work SET from_day = NULL")
                },
            )
        server.use {
            server.settled()
            for (name in listOf("anna", "bo")) {
                val client = server.signedIn(name)
                val days = client.get("/portfolio/values")["days"].toList()
                val graded = client.get("/portfolio/values?graded=true")["days"].toList()
                assertThat(days).isNotEmpty()
                assertThat(graded.map { (it.deepCopy() as ObjectNode).apply { remove("graded") } }).isEqualTo(days)
                assertThat(graded).allSatisfy { assertThat(it.get("graded").size()).isZero() }
            }
        }
    }

    private fun readConditions(jdbc: JdbcTemplate) =
        jdbc.query("SELECT id, condition, rev FROM portfolio_copy ORDER BY id") { row, _ ->
            tuple(row.getString(1), row.getString(2), row.getLong(3))
        }

    /** In the order they were run. */
    private fun readMigrations(jdbc: JdbcTemplate) =
        jdbc.queryForList(
            "SELECT version FROM flyway_schema_history WHERE success = ? ORDER BY installed_rank",
            String::class.java,
            true,
        )

    /**
     * Every table that was there in version 2 or 4, without the columns that number 5 adds, how often it was marked, and
     * the feed that number 11 adds.
     */
    private fun readEverything(jdbc: JdbcTemplate) =
        listOf(
            "server_state",
            "feed",
            "card_set",
            "card",
            "card_image",
            "price_series",
            "price_point",
            "price_source",
            "app_user",
            "session",
            "identity",
            "oidc_attempt",
            "sync_key",
            "portfolio_copy",
            "portfolio_change",
            "portfolio_value",
            "portfolio_value_work",
            "portfolio_copy_past",
        ).associateWith { table ->
            jdbc
                .queryForList("SELECT * FROM $table")
                .filterNot { row -> table == "feed" && row["name"] in setOf("fingerprints", "graded_prices") }
                .map { row -> (row - ADDED).toString() }
                .sorted()
        }

    /** As the version before leaves it, with the value of a day worked out already. */
    private fun fillVersionTwo(database: DataSource) {
        fillVersionOne(database)
        Flyway
            .configure()
            .dataSource(database)
            .target("2")
            .load()
            .migrate()
        val jdbc = JdbcTemplate(database)

        fun insert(
            table: String,
            vararg values: Any?,
        ) {
            jdbc.update("INSERT INTO $table VALUES (${values.joinToString { "?" }})", *values)
        }
        insert("server_state", 1, "made-up-epoch")

        // All days, as the server had worked them out: a later version does it again, and may not get to anything else.
        fun insertDay(
            user: String,
            offset: Int,
            value: Int,
            copies: Int,
            older: Int,
            fromPrices: Int?,
            fromCards: Int?,
        ) = insert(
            "portfolio_value",
            "id-$user",
            "cardmarket",
            "EUR",
            newest + offset,
            value,
            copies,
            0,
            older,
            fromPrices,
            fromCards,
            1,
        )
        insertDay("anna", -4, 300, 2, 0, null, null)
        insertDay("anna", -3, 1420, 3, 0, 20, 1100)
        insertDay("anna", -2, 1420, 3, 3, 0, 0)
        insertDay("anna", -1, 1030, 2, 0, -180, -210)
        insertDay("anna", 0, 1340, 2, 0, 310, 0)
        insertDay("bo", -1, 900, 1, 0, null, null)
        insertDay("bo", 0, 1200, 1, 0, 300, 0)
        insert("portfolio_copy_past", "id-anna", FIRST, toNoon(-5), "reverse", "")
        insert("portfolio_change", "id-anna", "00000000-0000-4000-8000-000000000009", toNoon(0))
        jdbc.update("UPDATE portfolio_value_work SET from_day = NULL, rev = 1")
    }

    private fun readValues(
        client: Client,
        query: String = "",
    ): List<Tuple> {
        val answer = client.get("/portfolio/values$query")
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        // Sorted by day, as they come in the order they changed.
        return answer["days"].toList().sortedBy { it.get("day").asString() }.map {
            assertThat(it.get("source").asString()).isEqualTo("cardmarket")
            tuple(
                it.get("day").asString(),
                it.get("value").asLong(),
                it.get("copies").asInt(),
                it.get("olderPrice").asInt(),
                it.readNumber("fromPrices"),
                it.readNumber("fromCards"),
            )
        }
    }

    private fun JsonNode.readNumber(field: String) = get(field)?.asLong()

    private fun readRows(jdbc: JdbcTemplate) =
        mapOf(
            "portfolio_copy" to "user_id, id",
            "price_point" to "series_id, day",
            "app_user" to "id",
        ).mapValues { (table, order) -> jdbc.queryForList("SELECT * FROM $table ORDER BY $order").map { it - ADDED } }

    private fun describeMoss(number: Int) =
        mapOf(
            "id" to "en/moss-$number",
            "name" to "Pebblit",
            "number" to "$number",
            "setID" to "moss",
            "setName" to "Moss Hollow",
            "versions" to listOf("normal", "reverse"),
        )

    private fun fillVersionOne(database: DataSource) {
        Flyway
            .configure()
            .dataSource(database)
            .target("1")
            .load()
            .migrate()
        val jdbc = JdbcTemplate(database)

        fun insert(
            table: String,
            vararg values: Any?,
        ) {
            jdbc.update("INSERT INTO $table VALUES (${values.joinToString { "?" }})", *values)
        }

        insert("card_set", "en/moss", "en", """{"id":"en/moss","name":"Moss Hollow"}""", false, 1, 0)
        for (number in 1..2) {
            val body = """{"id":"en/moss-$number","set":"en/moss","name":"Pebblit","number":"$number"}"""
            insert("card", "en/moss-$number", "en/moss", "en", number, body, "{}", null, null, false, 1, 0)
        }

        // By day, from four days before the newest one. The day in the middle is missing.
        val days = listOf(-4, -3, -1, 0)

        fun insertSeries(
            id: Int,
            card: Int,
            version: String,
            vararg amounts: Pair<Int?, Int?>,
        ) {
            val (market, low) = amounts.last()
            insert("price_series", id, "en/moss-$card", "en", version, "cardmarket", "EUR", newest, market, low, 1)
            days.zip(amounts).forEach { (day, amount) ->
                insert("price_point", id, newest + day, amount.first, amount.second)
            }
        }
        insertSeries(1, 1, "normal", 100 to 50, 110 to 50, 130 to 50, 140 to 50)
        insertSeries(2, 1, "reverse", 200 to null, 210 to null, 230 to null, 240 to null)
        // Without a market price, the low one counts.
        insertSeries(3, 2, "normal", 1000 to 500, 1100 to 500, null to 900, 1200 to 900)
        insert("price_source", "cardmarket", "EUR", newest)
        jdbc.update("UPDATE feed SET rev = 1")

        fun insertUser(
            name: String,
            administrator: Boolean,
            rev: Int,
        ) = insert("app_user", "id-$name", name, name, null, null, false, null, administrator, false, rev, 0)
        insertUser(Server.ADMIN, true, 0)
        insertUser("anna", false, 2)
        insertUser("bo", false, 1)

        fun insertCopy(
            user: String,
            id: String,
            card: Int,
            version: String,
            added: Int,
            removed: Int?,
            rev: Int,
        ) = insert(
            "portfolio_copy",
            "id-$user",
            id,
            "en/moss-$card",
            Answer.mapper.writeValueAsString(describeMoss(card)),
            version,
            "",
            toNoon(added),
            removed?.let(::toNoon),
            rev,
        )
        insertCopy("anna", FIRST, 1, "normal", -10, null, 1)
        insertCopy("anna", SECOND, 2, "normal", -3, null, 1)
        insertCopy("anna", "00000000-0000-4000-8000-000000000003", 1, "reverse", -4, -1, 2)
        insertCopy("bo", BOS, 2, "normal", -1, null, 1)
    }

    private companion object {

        val ADDED =
            setOf(
                "marks",
                "confirmed_at",
                "refreshes",
                "backoffice",
                "in_users_group",
                "refresh_token",
                "identity_id",
                "token_provider",
                "token_key",
                "next_token_key",
                "ask_at",
                "picture",
                "grading_company",
                "grading_grade",
                "grading_number",
                "graded_rev",
            )
        const val FIRST = "00000000-0000-4000-8000-000000000001"
        const val SECOND = "00000000-0000-4000-8000-000000000002"
        const val BOS = "00000000-0000-4000-8000-000000000004"
    }
}
