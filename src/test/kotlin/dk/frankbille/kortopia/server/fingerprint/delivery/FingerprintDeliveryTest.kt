package dk.frankbille.kortopia.server.fingerprint.delivery

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fingerprint.FingerprintPhone
import dk.frankbille.kortopia.server.fixture.METHOD
import dk.frankbille.kortopia.server.fixture.base64
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.encodedFingerprint
import dk.frankbille.kortopia.server.fixture.fingerprint
import dk.frankbille.kortopia.server.fixture.fingerprintLine
import dk.frankbille.kortopia.server.fixture.fingerprints
import dk.frankbille.kortopia.server.fixture.gzip
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.listedFingerprints
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.pictureChecksum
import dk.frankbille.kortopia.server.fixture.pictureFingerprint
import dk.frankbille.kortopia.server.fixture.refusals
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.removedFingerprints
import dk.frankbille.kortopia.server.fixture.saved
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.web.sha256
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.awt.Color
import java.time.Duration

private const val DELIVER = "/ingest/fingerprints?method=$METHOD"

class FingerprintDeliveryTest {

    private val server = Server.shared

    private lateinit var sync: Client

    private lateinit var user: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        user = server.signedIn("reader")
        sync.sets(set("en/mh"))
        sync.cards(card("en/mh-1"), card("en/mh-2"), card("en/mh-3"))
    }

    /** More cards than the three there are. */
    private fun deliverCards(amount: Int): List<String> {
        val ids = (1..amount).map { "en/mh-$it" }
        sync.cards(*ids.map { card(it) }.toTypedArray())
        return ids
    }

    private fun Answer.assertNothingSaved(code: String) {
        assertThat(status).describedAs(text).isEqualTo(422)
        assertThat(get("saved").asBoolean()).isFalse()
        assertThat(get("code").asString()).isEqualTo(code)
    }

    @Nested
    inner class Saving {

        @Test
        fun `counts the cards that are added, changed, unchanged and removed`() {
            val first =
                sync.fingerprints(
                    fingerprintLine("en/mh-1", 1),
                    fingerprintLine("en/mh-2", 2),
                    fingerprintLine("en/mh-3", 3),
                )
            assertThat(first.counts()).containsExactly(3, 0, 0, 0)

            val second =
                sync.fingerprints(
                    fingerprintLine("en/mh-1", 1),
                    fingerprintLine("en/mh-2", 4),
                    removedFingerprints("en/mh-3"),
                )

            assertThat(second.counts()).containsExactly(0, 1, 1, 1)
            assertThat(sync.fingerprints(fingerprintLine("en/mh-3", 3)).counts()).containsExactly(1, 0, 0, 0)
        }

        @Test
        fun `the same delivery twice changes nothing, and no phone hears of the second`() {
            val lines = arrayOf(fingerprintLine("en/mh-1", 1, 2), fingerprintLine("en/mh-2", 3))
            sync.fingerprints(*lines)
            val phone = FingerprintPhone(user).fetch()
            val cursor = phone.cursor
            phone.received.clear()

            assertThat(sync.fingerprints(*lines).counts()).containsExactly(0, 0, 2, 0)

            assertThat(phone.fetch().received).isEmpty()
            assertThat(phone.cursor).isEqualTo(cursor)
        }

        @Test
        fun `another picture for the same fingerprint is a change`() {
            sync.fingerprints(fingerprintLine("en/mh-1", 1))
            val line =
                mapOf(
                    "card" to "en/mh-1",
                    "fingerprints" to listOf(pictureFingerprint(pictureChecksum(2), encodedFingerprint(1))),
                )

            assertThat(sync.fingerprints(line).counts()).containsExactly(0, 1, 0, 0)
            assertThat(sync.listedFingerprints()).containsExactly("en/mh-1" to listOf(pictureChecksum(2)))
        }

        @Test
        fun `a line replaces everything the card had, and keeps the order`() {
            sync.fingerprints(fingerprintLine("en/mh-1", 2, 1))
            val phone = FingerprintPhone(user).fetch()

            assertThat(phone.cards["en/mh-1"]).containsExactly(encodedFingerprint(2), encodedFingerprint(1))
            assertThat(sync.listedFingerprints())
                .containsExactly("en/mh-1" to listOf(pictureChecksum(2), pictureChecksum(1)))

            assertThat(sync.fingerprints(fingerprintLine("en/mh-1", 1)).counts()).containsExactly(0, 1, 0, 0)

            assertThat(phone.fetch().cards["en/mh-1"]).containsExactly(encodedFingerprint(1))
            assertThat(sync.listedFingerprints()).containsExactly("en/mh-1" to listOf(pictureChecksum(1)))
        }

        @Test
        fun `takes as many as ten fingerprints of a card`() {
            val seeds = IntArray(10) { it + 1 }

            sync.fingerprints(fingerprintLine("en/mh-1", *seeds))

            assertThat(FingerprintPhone(user).fetch().cards["en/mh-1"])
                .containsExactlyElementsOf(seeds.map(::encodedFingerprint))
        }

        @Test
        fun `takes compressed lines`() {
            val line = Answer.mapper.writeValueAsString(fingerprintLine("en/mh-1", 1))

            val answer =
                sync.send("POST", DELIVER, gzip(line), "application/x-ndjson", "Content-Encoding" to "gzip")

            assertThat(answer.saved().counts()).containsExactly(1, 0, 0, 0)
        }
    }

    @Nested
    inner class Removing {

        @Test
        fun `a phone that has the card gets an empty list, and a new phone gets nothing of it`() {
            sync.fingerprints(fingerprintLine("en/mh-1", 1), fingerprintLine("en/mh-2", 2))
            val phone = FingerprintPhone(user).fetch()
            phone.received.clear()

            assertThat(sync.fingerprints(removedFingerprints("en/mh-1")).counts()).containsExactly(0, 0, 0, 1)

            assertThat(phone.fetch().received).containsExactly("en/mh-1")
            assertThat(phone.cards.keys).containsExactly("en/mh-2")
            assertThat(FingerprintPhone(user).fetch().received).containsExactly("en/mh-2")
        }

        @Test
        fun `removing what a card doesn't have changes nothing`() {
            sync.fingerprints(fingerprintLine("en/mh-1", 1))
            sync.fingerprints(removedFingerprints("en/mh-1"))
            val cursor = FingerprintPhone(user).fetch().cursor

            val answer = sync.fingerprints(removedFingerprints("en/mh-1"), removedFingerprints("en/mh-2"))

            assertThat(answer.counts()).containsExactly(0, 0, 2, 0)
            assertThat(FingerprintPhone(user, cursor = cursor).fetch().cursor).isEqualTo(cursor)
        }

        @Test
        fun `those of a removed card can be removed`() {
            sync.fingerprints(fingerprintLine("en/mh-1", 1))
            sync.cards(removed("en/mh-1"))

            assertThat(sync.fingerprints(removedFingerprints("en/mh-1")).counts()).containsExactly(0, 0, 0, 1)
            assertThat(sync.listedFingerprints()).isEmpty()
        }

        @Test
        fun `removes no more than a hundred cards unless it is allowed`() {
            val ids = deliverCards(101)
            sync.fingerprints(*ids.map { fingerprintLine(it, 1) }.toTypedArray())
            val removals = ids.map { removedFingerprints(it) }

            val refused = sync.deliver(DELIVER, removals)

            refused.assertNothingSaved("too_many_removals")
            assertThat(refused.counts()).containsExactly(0, 0, 0, 101)
            assertThat(sync.listedFingerprints()).hasSize(101)

            val allowed = sync.fingerprints(*removals.toTypedArray(), query = "&allowRemovals=101")

            assertThat(allowed.counts()).containsExactly(0, 0, 0, 101)
            assertThat(sync.listedFingerprints()).isEmpty()
        }
    }

    @Nested
    inner class Refusing {

        private val checksum = pictureChecksum(1)

        private val data = encodedFingerprint(1)

        private fun line(vararg fingerprints: Any?): Map<String, Any?> =
            mapOf("card" to "en/mh-1", "fingerprints" to fingerprints.toList())

        private fun assertRefused(
            line: Map<String, Any?>,
            code: String,
            detail: String,
        ) {
            val answer = sync.deliver(DELIVER, listOf(line))

            answer.assertNothingSaved("too_many_refused")
            assertThat(answer.refusals()).describedAs(detail).containsExactly(1 to code)
            assertThat(answer["refused"][0]["detail"].asString()).contains(detail)
            assertThat(sync.listedFingerprints()).isEmpty()
        }

        @Test
        fun `a fingerprint of the wrong size`() {
            for (size in listOf(0, 3071, 3073)) {
                val wrong = pictureFingerprint(checksum, base64(fingerprint(1).copyOf(size)))

                // Also the good one before it isn't saved.
                assertRefused(
                    line(pictureFingerprint(checksum, data), wrong),
                    "invalid",
                    "has 3072 bytes, and this has $size",
                )
            }
        }

        @Test
        fun `what isn't base64, and what has no data`() {
            for (wrong in listOf("not base64!", "****", null)) {
                assertRefused(line(pictureFingerprint(checksum, wrong)), "invalid", "as base64")
            }
        }

        @Test
        fun `a picture that is missing or isn't a checksum`() {
            val wrong =
                listOf(null, "", "abc", checksum.uppercase(), checksum.dropLast(1), "${checksum}0", "g".repeat(64))

            for (picture in wrong) {
                assertRefused(line(pictureFingerprint(picture, data)), "invalid", "'picture' must be the SHA-256")
            }
            assertRefused(line(null), "invalid", "'picture' must be the SHA-256")
        }

        @Test
        fun `a line with both, neither, or too many`() {
            val one = pictureFingerprint(checksum, data)

            assertRefused(line(one) + ("removed" to true), "invalid", "either 'fingerprints' or 'removed'")
            assertRefused(mapOf("card" to "en/mh-1"), "invalid", "'fingerprints' is missing")
            assertRefused(line(), "invalid", "'fingerprints' is missing")
            assertRefused(mapOf("card" to "en/mh-1", "removed" to false), "invalid", "'fingerprints' is missing")
            assertRefused(line(*Array(11) { one }), "invalid", "at most 10")
        }

        @Test
        fun `fields that aren't in the contract`() {
            assertRefused(line(pictureFingerprint(checksum, data)) + ("colour" to "green"), "invalid", "'colour'")
            assertRefused(line(pictureFingerprint(checksum, data) + ("colour" to "green")), "invalid", "'colour'")
        }

        @Test
        fun `a card that isn't there, or is removed`() {
            sync.cards(removed("en/mh-2"))

            for (card in listOf("en/nothing-1", "en/mh-2")) {
                assertRefused(fingerprintLine(card, 1), "unknown_card", "There is no such card")
            }
        }

        @Test
        fun `a second line about the same card`() {
            val ids = deliverCards(20)
            val lines = ids.map { fingerprintLine(it, 1) } + fingerprintLine("en/mh-1", 2)

            val answer = sync.deliver(DELIVER, lines)

            assertThat(answer.status).isEqualTo(200)
            assertThat(answer.counts()).containsExactly(20, 0, 0, 0)
            assertThat(answer.refusals()).containsExactly(21 to "duplicate")
            assertThat(FingerprintPhone(user).fetch().cards["en/mh-1"]).containsExactly(encodedFingerprint(1))
        }

        @Test
        fun `saves nothing when more than one in ten lines is refused`() {
            val ids = deliverCards(8)

            val answer = sync.deliver(DELIVER, ids.map { fingerprintLine(it, 1) } + "x" + "y")

            answer.assertNothingSaved("too_many_refused")
            assertThat(answer["refusedCount"].asInt()).isEqualTo(2)
            assertThat(sync.listedFingerprints()).isEmpty()
        }

        @Test
        fun `strict saves nothing if any line is refused`() {
            val ids = deliverCards(20)

            val answer = sync.deliver("$DELIVER&strict=true", ids.map { fingerprintLine(it, 1) } + "x")

            answer.assertNothingSaved("strict")
            assertThat(sync.listedFingerprints()).isEmpty()
        }

        @Test
        fun `saves nothing of a delivery that is cut off after many good lines`() {
            val ids = deliverCards(300)
            sync.fingerprints(fingerprintLine("en/mh-1", 1))
            val cursor = FingerprintPhone(user).fetch().cursor
            val text =
                ids
                    .mapIndexed { index, id -> Answer.mapper.writeValueAsString(fingerprintLine(id, index + 2)) }
                    .joinToString("\n")
            val zipped = gzip(text)

            // Past the first hundreds, which are written by then.
            for (size in listOf(zipped.size * 3 / 4, zipped.size - 4)) {
                val answer =
                    sync.send(
                        "POST",
                        DELIVER,
                        zipped.copyOf(size),
                        "application/x-ndjson",
                        "Content-Encoding" to "gzip",
                    )

                assertThat(answer.status).describedAs(answer.text).isEqualTo(400)
                assertThat(answer["code"].asString()).isEqualTo("invalid")
            }

            assertThat(sync.listedFingerprints()).containsExactly("en/mh-1" to listOf(pictureChecksum(1)))
            val phone = FingerprintPhone(user, cursor = cursor).fetch()
            assertThat(phone.received).isEmpty()
            assertThat(phone.cursor).isEqualTo(cursor)
        }

        @Test
        fun `needs a method`() {
            val line = Answer.mapper.writeValueAsString(fingerprintLine("en/mh-1", 1)).toByteArray()

            assertThat(sync.send("POST", "/ingest/fingerprints", line, "application/x-ndjson").status)
                .isEqualTo(400)
            assertThat(sync.get("/ingest/fingerprints").status).isEqualTo(400)
        }
    }

    @Nested
    inner class Listing {

        @Test
        fun `lists the cards that have some, also removed cards`() {
            sync.fingerprints(
                fingerprintLine("en/mh-3", 3),
                fingerprintLine("en/mh-1", 1),
                fingerprintLine("en/mh-2", 2),
            )
            sync.fingerprints(removedFingerprints("en/mh-2"))
            sync.cards(removed("en/mh-3"))

            assertThat(sync.listedFingerprints())
                .containsExactly("en/mh-1" to listOf(pictureChecksum(1)), "en/mh-3" to listOf(pictureChecksum(3)))
        }

        @Test
        fun `a new picture of a card leaves its fingerprint until a new one is delivered`() {
            val before = picture(300, 400)
            sync.images("large:en/mh-1" to before).saved()
            val line =
                mapOf(
                    "card" to "en/mh-1",
                    "fingerprints" to listOf(pictureFingerprint(sha256(before), encodedFingerprint(1))),
                )
            sync.fingerprints(line)
            val phone = FingerprintPhone(user).fetch()
            phone.received.clear()

            sync.images("large:en/mh-1" to picture(300, 400, colour = Color.RED)).saved()

            assertThat(phone.fetch().received).isEmpty()
            assertThat(FingerprintPhone(user).fetch().cards["en/mh-1"]).containsExactly(encodedFingerprint(1))
            assertThat(sync.listedFingerprints()).containsExactly("en/mh-1" to listOf(sha256(before)))

            sync.fingerprints(fingerprintLine("en/mh-1", 2))

            assertThat(phone.fetch().cards["en/mh-1"]).containsExactly(encodedFingerprint(2))
        }
    }

    @Nested
    inner class Remembering {

        private fun findRows(): List<List<Int>> =
            server.jdbcTemplate.query(
                "SELECT requests, added, unchanged, refused FROM delivery WHERE kind = 'fingerprints' " +
                    "ORDER BY began_at, id",
            ) { row, _ -> (1..4).map(row::getInt) }

        @Test
        fun `deliveries that follow each other are one, until a pause`() {
            sync.fingerprints(fingerprintLine("en/mh-1", 1))
            sync.fingerprints(fingerprintLine("en/mh-2", 2))
            sync.fingerprints(fingerprintLine("en/mh-2", 2))

            assertThat(findRows()).containsExactly(listOf(3, 2, 1, 0))

            server.clock.forward(Duration.ofMinutes(11))
            sync.fingerprints(fingerprintLine("en/mh-3", 3))

            assertThat(findRows()).containsExactly(listOf(3, 2, 1, 0), listOf(1, 1, 0, 0))
        }
    }
}
