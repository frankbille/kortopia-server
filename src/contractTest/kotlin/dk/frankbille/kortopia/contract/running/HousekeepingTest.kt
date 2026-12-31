package dk.frankbille.kortopia.contract.running

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PretendBank
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * What the server does by itself, one minute after it has started: it throws away what is old, and asks the bank
 * for exchange rates. Old rows are put in before that minute has passed.
 */
class HousekeepingTest {

    /** The last three weekdays before today, the oldest first. */
    private val days = generateSequence(LocalDate.now(ZoneOffset.UTC).minusDays(1)) { it.minusDays(1) }
        .filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }
        .take(3)
        .toList()
        .reversed()

    private val now = System.currentTimeMillis()

    private val bank = bank()
    private val unasked = bank()
    private val server = TestServer(
        settings = mapOf("KORTOPIA_EXCHANGE_RATES" to "true", "KORTOPIA_EXCHANGE_RATES_URL" to bank.address),
    )
    // Straight away, and before the other server starts: the minute has begun.
    init {
        putInRows()
    }

    private val without = TestServer(
        settings = mapOf("KORTOPIA_EXCHANGE_RATES" to "false", "KORTOPIA_EXCHANGE_RATES_URL" to unasked.address),
    )
    private val kept = KeptAnswers()

    init {
        putInChange(without, "old", daysOld = 401)
    }

    @BeforeAll
    fun waitForTheMinute() {
        server.waitUntil("the old rows are gone", within = Duration.ofMinutes(3)) {
            names("SELECT id FROM portfolio_change") == listOf("younger")
        }
        server.waitUntil("the old scans are gone") { names("SELECT id FROM scan") == listOf("younger") }
        server.waitUntil("the rates are saved") { names("SELECT day FROM exchange_rate").size == 3 }
        without.waitUntil("the other server has done the same", within = Duration.ofMinutes(3)) {
            without.database.rows("SELECT id FROM portfolio_change").isEmpty()
        }
        kept.call(days[0].toString(), "the first day")
        kept.call(days[1].toString(), "the second day")
        kept.call(days[2].toString(), "the last day")
    }

    @AfterAll
    fun stop() {
        server.close()
        without.close()
        bank.close()
        unasked.close()
    }

    @Nested
    inner class WhatIsOld {

        @Test
        fun `sessions that have expired are thrown away`() {
            assertThat(names("SELECT id FROM session WHERE device = 'A row of the test'")).containsExactly("younger")
        }

        @Test
        fun `sessions of the backoffice that have expired are thrown away`() {
            assertThat(names("SELECT id FROM backoffice_session")).containsExactly("younger")
        }

        @Test
        fun `sign-ins at a provider that have expired are thrown away`() {
            assertThat(names("SELECT state_hash FROM oidc_attempt")).containsExactly("younger")
        }

        @Test
        fun `administrators of the backoffice are forgotten after 365 days`() {
            assertThat(names("SELECT subject FROM backoffice_administrator")).containsExactly("younger")
        }

        @Test
        fun `deliveries are forgotten after 365 days`() {
            assertThat(names("SELECT id FROM delivery")).containsExactly("younger")
        }

        @Test
        fun `changes to portfolios are forgotten after 400 days`() {
            assertThat(names("SELECT id FROM portfolio_change")).containsExactly("younger")
        }

        @Test
        fun `scans are deleted after 365 days, with their replays`() {
            assertThat(names("SELECT id FROM scan")).containsExactly("younger")
            assertThat(names("SELECT scan_id FROM scan_replay")).containsExactly("younger")
        }
    }

    @Nested
    inner class ExchangeRates {

        @Test
        fun `the bank is asked once, and is told nothing about anybody`() {
            val headers = bank.requests.single()

            assertThat(headers.map { it.substringBefore(':').lowercase() })
                .doesNotContain("authorization", "cookie", "from", "origin", "referer")
            assertThat(headers.joinToString()).doesNotContain("keeper", "example.org")
        }

        @Test
        fun `each day is saved as the bank wrote it`() {
            val rows = server.database.rows("SELECT day, rates FROM exchange_rate ORDER BY day")

            assertThat(rows.map { (it.getValue("day") as Number).toLong() })
                .containsExactlyElementsOf(days.map(LocalDate::toEpochDay))
            assertThat(rows.map { it.getValue("rates") }).containsExactly(
                """{"DKK":7.5012,"EUR":1,"USD":1.25}""",
                """{"DKK":7.5023,"EUR":1,"USD":1.2512}""",
                """{"DKK":7.5034,"EUR":1,"USD":1.2524}""",
            )
        }

        @Test
        fun `the app gets the newest day`() {
            kept.compare("running/rates", server.administrator().get("/rates"))
        }

        @Test
        fun `the app gets all days`() {
            kept.compare("running/rates-history", server.administrator().get("/rates/history"))
        }

        @Test
        fun `with exchange rates turned off the bank is never asked`() {
            assertThat(unasked.requests).isEmpty()
        }
    }

    private fun bank(): PretendBank =
        PretendBank(
            mapOf(
                days[0].toString() to mapOf("USD" to "1.2500", "DKK" to "7.5012"),
                days[1].toString() to mapOf("USD" to "1.2512", "DKK" to "7.5023"),
                days[2].toString() to mapOf("USD" to "1.2524", "DKK" to "7.5034"),
            ),
        )

    private fun names(sql: String): List<Any?> =
        server.database.rows(sql).map { it.values.single() }

    /** Of each kind, one that is old enough to go, and one beside it that is a little younger. */
    private fun putInRows() {
        val justEnded = now - 1000
        val endsSoon = now + Duration.ofHours(1).toMillis()
        putInEnding("old", justEnded)
        putInEnding("younger", endsSoon)
        putInYearOld("old", daysOld = 366)
        putInYearOld("younger", daysOld = 364)
        putInChange(server, "old", daysOld = 401)
        putInChange(server, "younger", daysOld = 399)
        server.database.update("INSERT INTO scan_collection (user_id, number) SELECT id, 1 FROM app_user")
        putInScan("old", daysOld = 366)
        putInScan("younger", daysOld = 364)
    }

    /** With a replay of it. */
    private fun putInScan(
        id: String,
        daysOld: Long,
    ) {
        server.database.update(
            """
            INSERT INTO scan
                (user_id, id, revision, scanned_at, device, app, data, system, answer, offered, considered, numbers,
                 truth, outcome, same_picture, number_reading)
            SELECT id, ?, 1, ?, 'iPhone18,1', '1.0', 'moss/1', '26.5', 'GAVE_UP', '', '', '',
                'UNKNOWN', 'GAVE_UP', FALSE, 'NONE'
            FROM app_user
            """.trimIndent(),
            id,
            daysAgo(daysOld),
        )
        server.database.update(
            """
            INSERT INTO scan_replay
                (user_id, scan_id, app, data, received_at, system, answer, offered, considered, numbers,
                 outcome, same_picture, number_reading)
            SELECT id, ?, '1.1', 'moss/1', ?, '26.5', 'GAVE_UP', '', '', '', 'GAVE_UP', FALSE, 'NONE'
            FROM app_user
            """.trimIndent(),
            id,
            now,
        )
    }

    /** What says itself when it ends. */
    private fun putInEnding(
        name: String,
        expiresAt: Long,
    ) {
        server.database.update(
            """
            INSERT INTO session (id, user_id, key_hash, device, signed_in_at, last_used_at, expires_at)
            SELECT ?, id, ?, 'A row of the test', ?, ?, ? FROM app_user
            """.trimIndent(),
            name,
            name,
            now,
            now,
            expiresAt,
        )
        server.database.update(
            """
            INSERT INTO backoffice_session
                (id, key_hash, provider, issuer, subject, admins_group, name, signed_in_at, expires_at)
            VALUES (?, ?, 'main', 'https://id.example.org', ?, 'moss-keepers', 'ida', ?, ?)
            """.trimIndent(),
            name,
            name,
            name,
            now,
            expiresAt,
        )
        server.database.update(
            """
            INSERT INTO oidc_attempt
                (state_hash, provider, nonce, verifier, browser_hash, app_challenge, app_state, expires_at, backoffice)
            VALUES (?, 'main', 'nonce', 'verifier', 'browser', 'challenge', 'state', ?, FALSE)
            """.trimIndent(),
            name,
            expiresAt,
        )
    }

    /** What is kept for a year. */
    private fun putInYearOld(
        name: String,
        daysOld: Long,
    ) {
        server.database.update(
            """
            INSERT INTO backoffice_administrator (issuer, subject, name, signed_in_at)
            VALUES ('https://id.example.org', ?, 'ida', ?)
            """.trimIndent(),
            name,
            daysAgo(daysOld),
        )
        server.database.update(
            """
            INSERT INTO delivery
                (id, kind, key_id, key_name, began_at, ended_at, requests, outcome,
                 added, changed, unchanged, removed, refused)
            VALUES (?, 'sets', 'a-key', 'Moss delivery', ?, ?, 1, 'saved', 0, 0, 0, 0, 0)
            """.trimIndent(),
            name,
            daysAgo(daysOld),
            daysAgo(daysOld),
        )
    }

    private fun putInChange(
        at: TestServer,
        id: String,
        daysOld: Long,
    ) {
        at.database.update(
            "INSERT INTO portfolio_change (user_id, id, received_at) SELECT id, ?, ? FROM app_user",
            id,
            daysAgo(daysOld),
        )
    }

    private fun daysAgo(count: Long): Long =
        now - Duration.ofDays(count).toMillis()
}
