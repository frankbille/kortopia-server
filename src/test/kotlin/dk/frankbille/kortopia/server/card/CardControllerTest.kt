package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.ids
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.saved
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration

class CardControllerTest {

    private val server = Server.shared

    private lateinit var sync: Client

    private lateinit var user: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        user = server.signedIn("reader")
    }

    private fun deliverLibrary() {
        sync.sets(set("en/mh"), set("ja/mh"), set("en/fen"))
        sync.cards(*(1..7).map { card("en/mh-$it", "en/mh") }.toTypedArray())
        sync.cards(*(1..3).map { card("ja/mh-$it", "ja/mh") }.toTypedArray())
        sync.cards(card("en/fen-1", "en/fen"))
    }

    private fun fetchEtag(path: String): String {
        val answer = user.get(path)
        assertThat(answer.status).isEqualTo(200)
        assertThat(answer.headers.firstValue("Cache-Control")).contains("private, no-cache")
        assertThat(answer.headers.allValues("Cache-Control")).hasSize(1)
        val etag = answer.headers.firstValue("ETag").get()
        assertThat(etag).startsWith("W/\"")

        val again = user.get(path, "If-None-Match" to etag)
        assertThat(again.status).isEqualTo(304)
        assertThat(again.headers.firstValue("ETag")).contains(etag)
        return etag
    }

    @Nested
    inner class Changes {

        @Test
        fun `pages of any size give everything exactly once`() {
            deliverLibrary()
            for (limit in listOf(1, 2, 3, 5, 14, 15, 5000)) {
                val phone = CatalogPhone(user).fetch(limit)

                assertThat(phone.received)
                    .describedAs("limit $limit")
                    .doesNotHaveDuplicates()
                    .hasSize(14)
                assertThat(phone.sets).hasSize(3)
                assertThat(phone.cards).hasSize(11)
            }
        }

        @Test
        fun `nothing is lost when things change between the pages`() {
            deliverLibrary()

            val phone =
                CatalogPhone(user).fetch(2) { page ->
                    if (page ==
                        1
                    ) {
                        sync.cards(
                            card("en/mh-1", "en/mh", "name" to "Gravelit"),
                            card("en/mh-8", "en/mh"),
                            removed("en/mh-7"),
                        )
                    }
                    if (page == 3) sync.cards(card("en/mh-2", "en/mh", "name" to "Gravelit"))
                    if (page == 4) sync.sets(set("en/new"))
                }

            assertThat(phone.sets).containsExactlyInAnyOrder("en/mh", "ja/mh", "en/fen", "en/new")
            assertThat(phone.cards.keys)
                .contains("en/mh-8")
                .doesNotContain("en/mh-7")
                .hasSize(11)
            assertThat(phone.cards["en/mh-1"]).isEqualTo("Gravelit")
            assertThat(phone.cards["en/mh-2"]).isEqualTo("Gravelit")
        }

        @Test
        fun `later only what changed comes, and what was removed is only told to those that may have it`() {
            deliverLibrary()
            val phone = CatalogPhone(user).fetch(5000)
            sync.cards(removed("en/fen-1"))
            sync.sets(removed("en/fen"), set("en/mh", "name" to "Fern Deep"))
            phone.received.clear()

            phone.fetch(1)

            assertThat(phone.received).containsExactlyInAnyOrder("en/fen-1", "en/fen", "en/mh")
            assertThat(phone.sets).containsExactlyInAnyOrder("en/mh", "ja/mh")

            val fresh = CatalogPhone(user).fetch(5000)
            assertThat(fresh.received).hasSize(12).doesNotContain("en/fen", "en/fen-1")
        }

        @Test
        fun `gives only the languages asked for, and a cursor is only good for the same`() {
            deliverLibrary()

            val japanese = CatalogPhone(user, "&language=ja").fetch(2)
            val both = CatalogPhone(user, "&language=ja&language=en").fetch(3)

            assertThat(japanese.received).hasSize(4).allMatch { it.startsWith("ja/") }
            assertThat(both.received).hasSize(14)
            assertThat(user.get("/changes/cards?language=en&language=ja&cursor=${both.cursor}").status).isEqualTo(200)

            for (query in listOf("", "&language=en", "&language=ja&language=da")) {
                val answer = user.get("/changes/cards?cursor=${japanese.cursor}$query")
                assertThat(answer.status).isEqualTo(410)
                assertThat(answer["code"].asString()).isEqualTo("cursor_expired")
            }
        }

        @Test
        fun `refuses cursors, limits and languages that are wrong`() {
            for (query in listOf(
                "cursor=nonsense",
                "limit=0",
                "limit=10001",
                "limit=many",
                "language=EN",
                "language=en%27",
            )) {
                for (feed in listOf("cards", "prices")) {
                    assertThat(user.get("/changes/$feed?$query").status)
                        .describedAs("$feed $query")
                        .isEqualTo(400)
                }
            }
            assertThat(user.get("/sets?language=..").status).isEqualTo(400)
        }

        @Test
        fun `cursors expire when the administrator says so`() {
            deliverLibrary()
            val cursor = CatalogPhone(user).fetch(5000).cursor

            assertThat(server.admin().post("/admin/expire-cursors").status).isEqualTo(204)

            assertThat(user.get("/changes/cards?cursor=$cursor").status).isEqualTo(410)
        }
    }

    @Nested
    inner class SetsAndCards {

        @Test
        fun `sets are listed newest first, those without a day last`() {
            sync.sets(
                set("en/old", "releaseDate" to "1999-01-09"),
                set("en/none"),
                set("en/newb", "releaseDate" to "2030-01-01"),
                set("en/newa", "releaseDate" to "2030-01-01"),
                set("ja/mid", "releaseDate" to "2010-05-05"),
            )

            assertThat(
                user.get("/sets").json.ids("sets"),
            ).containsExactly("en/newa", "en/newb", "ja/mid", "en/old", "en/none")
            assertThat(user.get("/sets?language=ja").json.ids("sets")).containsExactly("ja/mid")
        }

        @Test
        fun `cards of a set are in their order`() {
            sync.sets(set("en/mh"))
            sync.cards(
                card("en/mh-c", "en/mh", "position" to 1),
                card("en/mh-b", "en/mh", "position" to 2),
                card(
                    "en/mh-a",
                    "en/mh",
                    "position" to 2,
                ),
                card("en/mh-z", "en/mh"),
            )

            assertThat(
                user.get("/sets/en/mh").json.ids("cards"),
            ).containsExactly("en/mh-z", "en/mh-c", "en/mh-a", "en/mh-b")
        }

        @Test
        fun `looks up many cards at once`() {
            deliverLibrary()
            sync.cards(removed("en/mh-2"))

            val answer =
                user.post(
                    "/cards/lookup",
                    mapOf("ids" to listOf("en/mh-1", "en/mh-2", "ja/mh-3", "en/nothing-1", "en/mh-1")),
                )

            assertThat(answer.json.ids("cards")).containsExactlyInAnyOrder("en/mh-1", "ja/mh-3")
            assertThat(user.post("/cards/lookup", mapOf("ids" to emptyList<String>())).json.ids("cards")).isEmpty()
            assertThat(
                user.post("/cards/lookup", mapOf("ids" to listOf("nonsense")), wrong = true).status,
            ).isEqualTo(400)
            assertThat(
                user.post("/cards/lookup", mapOf("ids" to List(1001) { "en/mh-$it" }), wrong = true).status,
            ).isEqualTo(400)
        }

        @Test
        fun `there is nothing at the address of an unknown set or card`() {
            for (path in listOf(
                "/sets/en/none",
                "/cards/en/none-1",
                "/sets/EN/none",
                "/sets/en/none/prices",
                "/cards/en/none-1/prices",
            )) {
                val answer: Answer = user.get(path)
                assertThat(answer.status).describedAs(path).isEqualTo(404)
            }
        }
    }

    @Nested
    inner class SendingLittle {

        @Test
        fun `a set that hasn't changed isn't sent again`() {
            sync.sets(set("en/mh"), set("en/fen"))
            sync.cards(card("en/mh-1"), card("en/mh-2"))
            val seen = mutableListOf(fetchEtag("/sets/en/mh"))

            fun assertChangesTheSet(what: () -> Unit) {
                server.clock.forward(Duration.ofSeconds(1))
                what()
                val new = fetchEtag("/sets/en/mh")
                assertThat(seen).doesNotContain(new)
                assertThat(user.get("/sets/en/mh", "If-None-Match" to seen.last()).status).isEqualTo(200)
                seen.add(new)
            }

            assertChangesTheSet { sync.cards(card("en/mh-3")) }
            assertChangesTheSet { sync.cards(card("en/mh-1", "en/mh", "name" to "Gravelit")) }
            assertChangesTheSet { sync.cards(removed("en/mh-2")) }
            assertChangesTheSet { sync.cards(card("en/mh-3", "en/fen")) }
            assertChangesTheSet { sync.images("large:en/mh-1" to picture(300, 400)).saved() }
            assertChangesTheSet { sync.sets(set("en/mh", "name" to "Fern Deep")) }
        }

        @Test
        fun `the list of sets has an ETag of its own for each choice of languages`() {
            sync.sets(set("en/mh"), set("ja/mh"))
            val all = fetchEtag("/sets")
            val english = fetchEtag("/sets?language=en")

            assertThat(all).isNotEqualTo(english)

            sync.sets(set("ja/mh", "name" to "Fern Deep"))

            assertThat(fetchEtag("/sets")).isNotEqualTo(all)
            assertThat(fetchEtag("/sets?language=en")).isEqualTo(english)
        }

        @Test
        fun `big answers are compressed`() {
            deliverLibrary()

            assertThat(user.get("/changes/cards").headers.firstValue("Content-Encoding")).contains("gzip")
            assertThat(sync.get("/ingest/cards").headers.firstValue("Content-Encoding")).contains("gzip")
        }
    }
}
