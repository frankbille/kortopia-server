package dk.frankbille.kortopia.server.fingerprint

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Contract
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.METHOD
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.encodedFingerprint
import dk.frankbille.kortopia.server.fixture.fingerprintLine
import dk.frankbille.kortopia.server.fixture.fingerprints
import dk.frankbille.kortopia.server.fixture.listedFingerprints
import dk.frankbille.kortopia.server.fixture.pictureChecksum
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

private const val OTHER_METHOD = "other-method"

class FingerprintControllerTest {

    private val server = Server.shared

    private lateinit var sync: Client

    private lateinit var user: Client

    private val english = (1..5).map { "en/mh-$it" }

    private val japanese = (1..3).map { "ja/mh-$it" }

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        user = server.signedIn("reader")
        sync.sets(set("en/mh"), set("ja/mh"))
        sync.cards(*(english + japanese).map { card(it) }.toTypedArray())
    }

    private fun deliverAll() {
        sync.fingerprints(*english.mapIndexed { index, id -> fingerprintLine(id, index + 1) }.toTypedArray())
        sync.fingerprints(*japanese.mapIndexed { index, id -> fingerprintLine(id, index + 11) }.toTypedArray())
    }

    private fun assertExpired(query: String) {
        val answer = user.get("/changes/fingerprints?method=$METHOD$query")
        assertThat(answer.status).describedAs(query).isEqualTo(410)
        assertThat(answer["code"].asString()).isEqualTo("cursor_expired")
    }

    @Nested
    inner class Changes {

        @Test
        fun `pages of any size give each card exactly once`() {
            deliverAll()

            for (limit in listOf(1, 2, 3, 8, 1000)) {
                val phone = FingerprintPhone(user).fetch(limit)

                assertThat(phone.received)
                    .describedAs("limit $limit")
                    .containsExactlyInAnyOrderElementsOf(english + japanese)
                assertThat(phone.cards["en/mh-2"]).containsExactly(encodedFingerprint(2))
                assertThat(phone.cards["ja/mh-3"]).containsExactly(encodedFingerprint(13))
            }
        }

        @Test
        fun `a phone that stopped goes on where it was`() {
            deliverAll()
            var stopped = ""
            val first = FingerprintPhone(user)
            runCatching {
                first.fetch(3) { page ->
                    if (page == 1) {
                        stopped = first.cursor
                        error("The phone was put away")
                    }
                }
            }

            val later = FingerprintPhone(user, cursor = stopped).fetch(3)

            assertThat(first.received).hasSize(3)
            assertThat(first.received + later.received).containsExactlyInAnyOrderElementsOf(english + japanese)
        }

        @Test
        fun `nothing is lost when fingerprints are delivered between the pages`() {
            sync.fingerprints(*english.take(4).map { fingerprintLine(it, 1) }.toTypedArray())

            val phone =
                FingerprintPhone(user).fetch(1) { page ->
                    if (page == 1) sync.fingerprints(fingerprintLine("en/mh-1", 2), fingerprintLine("en/mh-5", 3))
                    if (page == 3) sync.fingerprints(fingerprintLine("en/mh-2", 4))
                }

            assertThat(phone.cards.keys).containsExactlyInAnyOrderElementsOf(english)
            assertThat(phone.cards["en/mh-1"]).containsExactly(encodedFingerprint(2))
            assertThat(phone.cards["en/mh-2"]).containsExactly(encodedFingerprint(4))
            assertThat(phone.cards["en/mh-5"]).containsExactly(encodedFingerprint(3))
        }

        @Test
        fun `gives only the languages asked for, and a cursor is only good for the same`() {
            deliverAll()

            val inEnglish = FingerprintPhone(user, "&language=en").fetch(2)
            val inJapanese = FingerprintPhone(user, "&language=ja").fetch(2)
            val inBoth = FingerprintPhone(user, "&language=ja&language=en").fetch(3)

            assertThat(inEnglish.received).containsExactlyInAnyOrderElementsOf(english)
            assertThat(inJapanese.received).containsExactlyInAnyOrderElementsOf(japanese)
            assertThat(inBoth.received).containsExactlyInAnyOrderElementsOf(english + japanese)
            for (query in listOf("", "&language=ja", "&language=en&language=ja")) {
                assertExpired("$query&cursor=${inEnglish.cursor}")
            }
        }

        @Test
        fun `a cursor of the cards is no good here`() {
            deliverAll()
            val cursor = user.get("/changes/cards")["cursor"].asString()

            assertExpired("&cursor=$cursor")
        }

        @Test
        fun `fingerprints of a removed card are still given, and a card that is brought back needs nothing`() {
            deliverAll()
            val phone = FingerprintPhone(user).fetch()

            sync.cards(removed("en/mh-2"))

            assertThat(FingerprintPhone(user).fetch().cards.keys).contains("en/mh-2")
            assertThat(sync.listedFingerprints().map { it.first }).contains("en/mh-2")

            sync.cards(card("en/mh-2"))
            phone.received.clear()

            assertThat(phone.fetch().received).isEmpty()
            assertThat(phone.cards["en/mh-2"]).containsExactly(encodedFingerprint(2))
        }

        @Test
        fun `after cursors have expired everything can be fetched again from the beginning`() {
            deliverAll()
            val cursor = FingerprintPhone(user).fetch().cursor

            assertThat(server.admin().post("/admin/expire-cursors").status).isEqualTo(204)

            assertExpired("&cursor=$cursor")
            assertThat(FingerprintPhone(user).fetch(3).cards).hasSize(8)
        }

        @Test
        fun `refuses limits, cursors and languages that are wrong, and needs a method`() {
            for (query in listOf("limit=0", "limit=1001", "limit=many", "cursor=nonsense", "language=EN")) {
                assertThat(user.get("/changes/fingerprints?method=$METHOD&$query").status)
                    .describedAs(query)
                    .isEqualTo(400)
            }
            assertThat(user.get("/changes/fingerprints").status).isEqualTo(400)
        }
    }

    @Nested
    inner class Methods {

        /** As a newer server would have left them. No request can do it here. */
        private fun insertOtherMethod(cards: List<String>) {
            server.transaction.executeWithoutResult {
                server.jdbcTemplate.update("UPDATE feed SET rev = rev + 1 WHERE name = 'fingerprints'")
                for (card in cards) {
                    server.jdbcTemplate.update(
                        "INSERT INTO card_fingerprint (method, card_id, language, amount, pictures, content, rev) " +
                            "SELECT ?, ?, ?, 1, ?, ?, rev FROM feed WHERE name = 'fingerprints'",
                        OTHER_METHOD,
                        card,
                        card.substringBefore('/'),
                        """["${pictureChecksum(99)}"]""",
                        ByteArray(100) { 7 },
                    )
                }
            }
        }

        private fun findOtherRows() =
            server.jdbcTemplate.queryForList(
                "SELECT card_id, amount, pictures, rev, length(content) AS bytes FROM card_fingerprint " +
                    "WHERE method = ? ORDER BY card_id",
                OTHER_METHOD,
            )

        @Test
        fun `what another method made is never given out or touched`() {
            sync.fingerprints(fingerprintLine("en/mh-1", 1))
            val phone = FingerprintPhone(user).fetch()
            insertOtherMethod(listOf("en/mh-1", "en/mh-2"))
            val others = findOtherRows()
            phone.received.clear()

            assertThat(phone.fetch().received).isEmpty()
            assertThat(FingerprintPhone(user).fetch().cards)
                .containsExactlyEntriesOf(mapOf("en/mh-1" to listOf(encodedFingerprint(1))))
            assertThat(sync.listedFingerprints()).containsExactly("en/mh-1" to listOf(pictureChecksum(1)))

            val added = sync.fingerprints(fingerprintLine("en/mh-2", 2))
            val changed = sync.fingerprints(fingerprintLine("en/mh-1", 3))

            assertThat(added.counts()).containsExactly(1, 0, 0, 0)
            assertThat(changed.counts()).containsExactly(0, 1, 0, 0)
            assertThat(findOtherRows()).isEqualTo(others).hasSize(2)
            assertThat(user.get("/changes/fingerprints?method=$OTHER_METHOD").status).isEqualTo(404)
        }

        @Test
        fun `an unknown method is not found`() {
            val asked =
                listOf(
                    user.get("/changes/fingerprints?method=$OTHER_METHOD"),
                    sync.get("/ingest/fingerprints?method=$OTHER_METHOD"),
                    sync.deliver("/ingest/fingerprints?method=$OTHER_METHOD", listOf(fingerprintLine("en/mh-1", 1))),
                )

            for (answer in asked) {
                assertThat(answer.status).describedAs(answer.text).isEqualTo(404)
                assertThat(answer["code"].asString()).isEqualTo("not_found")
            }
            assertThat(FingerprintPhone(user).fetch().received).isEmpty()
        }

        @Test
        fun `the contract has the same methods as the server`() {
            assertThat(Contract.allowedTexts("FingerprintMethod"))
                .isEqualTo(FingerprintMethod.entries.map { it.id })
        }
    }

    @Nested
    inner class RowsThatAreGone {

        @Test
        fun `are added by the next delivery, and reach the phones`() {
            deliverAll()
            val phone = FingerprintPhone(user).fetch()
            // As after putting back a backup that lacks some.
            server.transaction.executeWithoutResult {
                server.jdbcTemplate.update("DELETE FROM card_fingerprint WHERE card_id IN ('en/mh-1', 'en/mh-2')")
            }

            assertThat(sync.listedFingerprints().map { it.first })
                .containsExactlyElementsOf(english.drop(2) + japanese)

            val answer = sync.fingerprints(fingerprintLine("en/mh-1", 1), fingerprintLine("en/mh-2", 2))

            assertThat(answer.counts()).containsExactly(2, 0, 0, 0)
            phone.received.clear()
            assertThat(phone.fetch().received).containsExactlyInAnyOrder("en/mh-1", "en/mh-2")
            assertThat(FingerprintPhone(user).fetch().cards).hasSize(8)
        }
    }
}
