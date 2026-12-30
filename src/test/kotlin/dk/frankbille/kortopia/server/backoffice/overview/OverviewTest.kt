package dk.frankbille.kortopia.server.backoffice.overview

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.fingerprintLine
import dk.frankbille.kortopia.server.fixture.fingerprints
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.removedFingerprints
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class OverviewTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun overview() = Backoffice.signedIn().get("/backoffice")

    private fun catalog() {
        sync.sets(set("en/moss1"))
        sync.cards(card("en/moss1-001"), card("en/moss1-002"))
    }

    @Nested
    inner class WhatIsThere {

        @Test
        fun `an empty server says that there is nothing`() {
            val page = overview()
            assertThat(page.status).isEqualTo(200)
            assertThat(page.text)
                .contains("Something looks wrong There are no cards")
                .doesNotContain("All is well", "There are no prices")
            assertThat(page.text)
                .contains("Sets 0 Cards 0 Cards with a picture 0 Prices now 0 Prices over all days 0 Users 1")
            assertThat(page.text)
                .contains("Sets Never Cards Never Pictures Never Fingerprints Never Prices Never")
                .contains("Newest prices Not yet.")
            assertThat(page.text).contains("Space for pictures 0 bytes").doesNotContain("turned off")
            assertThat(page.html).contains("aria-current=\"page\"")
        }

        @Test
        fun `what is there is counted`() {
            sync.sets(set("en/moss1"), set("en/moss2"))
            sync.sets(removed("en/moss2"))
            sync.cards(card("en/moss1-001"), card("en/moss1-002"), card("en/moss1-003"))
            sync.cards(removed("en/moss1-003"))
            // The same picture for two cards is one file.
            val picture = picture(600, 825)
            sync.images(
                "large:en/moss1-001" to picture,
                "large:en/moss1-002" to picture,
                "small:en/moss1-001" to picture,
                "small:en/moss1-002" to picture,
            )
            sync.prices("2030-06-13", price("en/moss1-001", 100))
            sync.prices(
                "2030-06-14",
                price("en/moss1-001", 110),
                price("en/moss1-002", null, low = 5),
                price("en/moss1-002", null, version = "reverse"),
            )
            val users = server.bean<UserService>()
            val bo = server.createUser("bo", email = "bo@example.org", isEmailTrusted = true)
            server.changeUser(bo.id, ChangeUserInput(disabled = true))

            val page = overview()
            assertThat(page.text).contains("All is well")
            assertThat(page.text).contains(
                "Sets 1 Cards 2 Cards with a picture 2 Prices now 2 Prices over all days 4 Users 2 1 turned off",
            )
            assertThat(page.text).contains("Sets 15 June 2030, 14:00 just now Cards 15 June 2030, 14:00 just now")
            assertThat(page.rows).contains(listOf("cardmarket", "EUR", "14 June 2030"))
            assertThat(page.text).containsPattern(
                "Version dev Space for the database [0-9.]+ (KB|MB) Space for pictures ${Regex.escape(
                    Format.size(picture.size.toLong()),
                )} Free on the disk [0-9,.]+ (GB|TB) of",
            )
            // Nothing about who is here.
            assertThat(page.html).doesNotContain("bo@example.org", "example.org", sync.key!!)
        }

        @Test
        fun `cards with a fingerprint are counted, and it says when they last came`() {
            catalog()
            sync.cards(card("en/moss1-003"))
            sync.fingerprints(
                fingerprintLine("en/moss1-001", 1),
                fingerprintLine("en/moss1-002", 1),
                fingerprintLine("en/moss1-003", 1),
            )
            sync.fingerprints(removedFingerprints("en/moss1-002"))
            sync.cards(removed("en/moss1-003"))

            val page = overview()

            assertThat(page.text).contains("Cards with a picture 0 1 with a fingerprint Prices now 0")
            assertThat(page.text).contains("Fingerprints 15 June 2030, 14:00 just now Prices Never")
        }

        @Test
        fun `a long history of prices is guessed rather than counted`() {
            catalog()
            sync.prices("2030-06-13", price("en/moss1-001", 100), price("en/moss1-002", 200))
            sync.prices("2030-06-14", price("en/moss1-001", 110))
            val status = server.bean<OverviewPageService>()
            assertThat(status.countHistory()).isEqualTo(RowCount(3))
            // PostgreSQL only knows it after an ANALYZE, which it does by itself on a big table.
            server.jdbcTemplate.execute("ANALYZE price_point")
            assertThat(status.countHistory(exact = 2)).isEqualTo(RowCount(3, isAbout = true))
            server.jdbcTemplate.execute("TRUNCATE price_point")
            assertThat(status.countHistory(exact = 2)).isEqualTo(RowCount(0))
        }
    }

    @Nested
    inner class WhatLooksWrong {

        @Test
        fun `prices are old from the second day, which begins at midnight in Berlin`() {
            catalog()
            sync.prices("2030-06-14", price("en/moss1-001", 100))
            server.clock.now = Instant.parse("2030-06-15T21:59:59Z")
            assertThat(overview().text).contains("All is well")
            server.clock.now = Instant.parse("2030-06-15T22:00:00Z")
            val page = overview()
            assertThat(page.text)
                .contains("Something looks wrong No new prices from cardmarket (EUR) for 2 days")
                .doesNotContain("All is well")
            assertThat(page.rows).contains(listOf("cardmarket", "EUR", "14 June 2030 2 days old"))
        }

        @Test
        fun `each source of prices is looked at by itself`() {
            catalog()
            sync.prices("2030-06-15", price("en/moss1-001", 100))
            sync.prices("2030-06-12", price("en/moss1-001", 120), source = "tcgplayer", currency = "USD")
            val page = overview()
            assertThat(page.text)
                .contains("No new prices from tcgplayer (USD) for 3 days")
                .doesNotContain("from cardmarket")
        }

        @Test
        fun `cards without any price look wrong, but old cards don't`() {
            catalog()
            assertThat(overview().text).contains("Something looks wrong There are no prices")
            sync.prices("2030-06-15", price("en/moss1-001", 100))
            server.clock.forward(Duration.ofDays(1))
            val page = overview()
            assertThat(page.text).contains("All is well", "1 day ago")
        }
    }

    @Nested
    inner class LastDelivery {

        private fun arrivals() =
            server.jdbcTemplate
                .query("SELECT kind, at FROM last_delivery") { rs, _ ->
                    rs.getString(1) to
                        rs.getLong(2)
                }.toMap()

        @Test
        fun `a delivery with nothing new has arrived, one that wasn't saved or was empty hasn't`() {
            catalog()
            sync.images("large:en/moss1-001" to picture(600, 825))
            sync.prices("2030-06-14", price("en/moss1-001", 100))
            val first = server.clock.millis()
            assertThat(arrivals())
                .isEqualTo(mapOf("sets" to first, "cards" to first, "images" to first, "prices" to first))

            server.clock.forward(Duration.ofDays(2))
            catalog()
            sync.images("large:en/moss1-001" to picture(600, 825))
            sync.prices("2030-06-14", price("en/moss1-001", 100))
            val again = server.clock.millis()
            assertThat(arrivals())
                .isEqualTo(mapOf("sets" to again, "cards" to again, "images" to again, "prices" to again))

            server.clock.forward(Duration.ofHours(3))
            for (path in listOf(
                "/ingest/sets",
                "/ingest/cards",
                "/ingest/prices?source=cardmarket&currency=EUR&day=2030-06-17",
            )) {
                assertThat(sync.deliver(path, emptyList()).status).isEqualTo(200)
                val strict = path + if ('?' in path) "&strict=true" else "?strict=true"
                assertThat(sync.deliver(strict, listOf("not a line")).status).isEqualTo(422)
            }
            assertThat(sync.images("large:en/none-001" to picture(10, 10)).status).isEqualTo(422)
            assertThat(arrivals().values).containsOnly(again)
            assertThat(overview().text).contains("Prices 17 June 2030, 14:00 3 hours ago")
        }

        @Test
        fun `prices from before their arrival was remembered aren't said to never have come`() {
            catalog()
            sync.prices("2030-06-14", price("en/moss1-001", 100))
            server.jdbcTemplate.update("DELETE FROM last_delivery WHERE kind = 'prices'")
            assertThat(overview().text).contains("Prices Not recorded yet")
        }
    }
}
