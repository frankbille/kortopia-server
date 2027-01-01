package dk.frankbille.kortopia.contract.upgrade

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.server.ServerProgram
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.stored.StoredRows
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.Fingerprints
import dk.frankbille.kortopia.contract.world.ManyCards
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.PretendPortfolio
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.ClassOrderer
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestClassOrder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.relativeTo

/**
 * The version from before the rewrite fills a database and a folder, and then this version takes them over, as when the
 * server is updated. Nobody with a phone, a browser or a program that delivers notices.
 *
 * The groups are done in order. The first ones change nothing that the later ones, or a phone, can see.
 */
@TestClassOrder(ClassOrderer.OrderAnnotation::class)
class UpgradeTest {

    private val provider = PretendProvider(givesRefreshTokens = true)
    private val server = TestServer(
        ServerProgram.beforeTheRewrite,
        provider.settings() + BackofficeSignIn.settings + ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends"),
    )
    private lateinit var world: WorldBefore
    private lateinit var rowsBefore: Map<String, List<Map<String, Any?>>>
    private lateinit var picturesBefore: Map<String, String>
    private lateinit var daysOfTheUpdate: JsonNode

    /** Of a phone that has got [daysOfTheUpdate]. */
    private lateinit var valueCursor: String

    @BeforeAll
    fun update() {
        world = WorldBefore(server, provider)
        server.stop()
        rowsBefore = rowsToCompare()
        picturesBefore = pictureFiles()
        leaveWork()
        server.startAgain(ServerProgram.underTest)
        waitUntilTheWorkIsDone()
        val values = world.anna.get("/portfolio/values?cursor=${world.valueCursor}").expect(200)
        daysOfTheUpdate = values.json.get("days")
        valueCursor = values.text("cursor")
    }

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    @Order(1)
    inner class NothingIsNew {

        /**
         * It also worked everything out again that is made from the rest, so it comes to the same as the old version
         * did. What the days are worth is the exception, below.
         */
        @Test
        fun `starting changes nothing in the database`() {
            assertThat(rowsAfterTheStart.keys).containsAll(rowsBefore.keys)
            for ((table, rows) in rowsBefore) {
                val expected = when (table) {
                    // A later version has a feed of its own for the fingerprints, and one for the prices of graded cards,
                    // where nothing has happened.
                    "feed" -> rows + listOf("fingerprints", "graded_prices").map { mapOf("name" to it, "rev" to 0L) }

                    // And one after that remembers where a picture is, once the provider has said it.
                    "identity", "oidc_attempt" -> rows.map { it + ("picture" to null) }

                    // And later still a copy can be graded, which none was.
                    "portfolio_copy" -> rows.map { it + listOf("company", "grade", "number").associate(::noGrading) }

                    "portfolio_copy_past" -> rows.map { it + listOf("company", "grade").associate(::noGrading) }

                    else -> rows
                }
                assertThat(rowsAfterTheStart[table]?.sortedBy { it.toString() })
                    .describedAs(table)
                    .isEqualTo(expected.sortedBy { it.toString() })
            }
        }

        private fun noGrading(part: String): Pair<String, Any?> = "grading_$part" to null

        /**
         * Copy 101 was played from 11 June, and has been worth 40% of the price since a later version. In euro it was
         * 150, 150 and 145, and is 60, 60 and 58. In dollars it was 175 and 9000, and is 70 and 3600. The day before
         * is as it was, so it doesn't come.
         */
        @Test
        fun `a phone gets the days that have a worn copy, and no others`() {
            val days = daysOfTheUpdate.values().map { day ->
                listOf("day", "source", "value", "copies", "unpriced", "olderPrice", "fromPrices", "fromCards")
                    .joinToString(" ") { day.get(it)?.asString() ?: "-" }
            }

            assertThat(days).containsExactly(
                "2024-06-11 cardmarket 985 9 0 0 100 -60", // was 1075, of which 125 and 5
                "2024-06-11 tcgplayer 770 9 4 0 - -", // was 875
                "2024-06-12 cardmarket 835 9 1 8 0 -150", // was 925
                "2024-06-12 tcgplayer 30600 9 5 0 30005 -175", // was 36000, of which 35300 from prices
                "2024-06-13 cardmarket 653 9 1 0 -17 -165", // was 740, of which -20 from prices
            )
        }

        /** There are no prices for graded copies yet, so an app that asks for them gets the same numbers. */
        @Test
        fun `the days with graded prices are the days without`() {
            val days = world.anna.get("/portfolio/values").expect(200).json.get("days").values().toList()
            val graded = world.anna.get("/portfolio/values?graded=true").expect(200).json.get("days").values().toList()

            assertThat(days).isNotEmpty()
            assertThat(graded).allSatisfy { assertThat(it.get("graded")).isEmpty() }
            assertThat(graded.map { (it.deepCopy() as ObjectNode).apply { remove("graded") } }).isEqualTo(days)
        }

        @Test
        fun `the pictures are in the same files`() {
            assertThat(pictureFiles()).isEqualTo(picturesBefore)
        }

        @Test
        fun `every answer is the same, also the rest of what a phone had begun to get`() {
            world.remembered.forEach { it.checkThatItIsTheSame() }
        }

        @Test
        fun `the ETags are still good`() {
            assertThat(world.remembered.count { it.before.header("ETag") != null }).isGreaterThan(10)

            world.remembered.forEach { it.checkThatThePhoneHasItAlready() }
        }

        @Test
        fun `a phone that has everything gets nothing`() {
            checkThatPhonesGetNothing()
        }
    }

    @Nested
    @Order(2)
    inner class DeliveredAgain {

        @Test
        fun `the same sets and cards are unchanged`() {
            val sets = MossHollow.sets + ManyCards.set + WorldBefore.removed(WorldBefore.GONE_SET)
            val cards = MossHollow.cards + ManyCards.cards + WorldBefore.removed(WorldBefore.GONE_CARD)

            checkThatAllIsUnchanged("/ingest/sets", sets)
            checkThatAllIsUnchanged("/ingest/cards", cards)
            checkThatPhonesGetNothing()
        }

        @Test
        fun `what the server lists is what it takes as unchanged`() {
            for (path in listOf("/ingest/sets", "/ingest/cards")) {
                checkThatAllIsUnchanged(path, world.deliverer.get(path).text.lines().filter { it.isNotBlank() })
            }
            checkThatPhonesGetNothing()
        }

        @Test
        fun `the same prices are unchanged`() {
            val prices = listOf(
                MossHollow.price("en/moss1-001", market = 145, low = 0),
                MossHollow.price("en/moss1-001", "reverse"),
                MossHollow.price("en/moss1-002", low = 5),
            )

            checkThatAllIsUnchanged(MossHollow.pricesAddress(MossHollow.LAST_DAY), prices)
            checkThatPhonesGetNothing()
        }

        @Test
        fun `the same pictures are unchanged`() {
            val answer = world.deliverer.deliverPictures(world.pictures).expect(200)

            assertThat(answer.json.get("unchanged").asInt()).describedAs(answer.text).isEqualTo(world.pictures.size)
            assertThat(pictureFiles()).isEqualTo(picturesBefore)
            checkThatPhonesGetNothing()
        }

        @Test
        fun `the same portfolio changes and the same import do nothing`() {
            val sync = world.anna.post(
                "/portfolio/sync",
                mapOf("cursor" to world.portfolioCursor, "changes" to PretendPortfolio.everythingThatCanHappen),
            ).expect(200)
            val import = world.anna.post("/portfolio/import", PretendPortfolio.import).expect(200)

            assertThat(sync.json.get("copies")).isEmpty()
            assertThat(sync.json.get("refused")).isEmpty()
            assertThat(import.text).isEqualTo("""{"added":0,"known":3}""")
            checkThatPhonesGetNothing()
        }

        /** An iPhone writes ids in capitals. */
        @Test
        fun `an entry whose id has letters is known in capitals and in lower case`() {
            for (id in listOf(PretendPortfolio.ID_IN_CAPITALS, PretendPortfolio.ID_IN_CAPITALS.lowercase())) {
                val answer = world.anna.post("/portfolio/import", PretendPortfolio.importWithLetters(id)).expect(200)

                assertThat(answer.text).describedAs(id).isEqualTo("""{"added":0,"known":2}""")
            }
            checkThatPhonesGetNothing()
        }

        private fun checkThatAllIsUnchanged(
            path: String,
            lines: List<Any>,
        ) {
            val answer = world.deliverer.deliver(path, lines).expect(200)
            val rest = """"removed":0,"refusedCount":0,"refused":[]}"""
            assertThat(answer.text)
                .isEqualTo("""{"saved":true,"added":0,"changed":0,"unchanged":${lines.size},$rest""")
        }
    }

    @Nested
    @Order(3)
    inner class StillSignedIn {

        @Test
        fun `with a password`() {
            val annasNewPhone = server.anonymous().signIn("anna", TestServer.PASSWORD, "a new phone")
            annasNewPhone.get("/me").expect(200)
            server.administrator().get("/admin/users").expect(200)
        }

        @Test
        fun `a key that was renewed and not used works, and then ends the old one`() {
            world.annasTablet.get("/me").expect(200)
            world.annasTabletAfterRenewing.get("/me").expect(200)
            world.annasTablet.get("/me").expect(401)
        }

        @Test
        fun `the provider is asked again about somebody who signed in there`() {
            checkThatTheProviderIsAskedAbout(world.bosPhone)
            // The new version has saved the next token, and has to be able to open that as well.
            checkThatTheProviderIsAskedAbout(world.bosPhone)
        }

        @Test
        fun `the provider is asked again with a key that was renewed and not used`() {
            checkThatTheProviderIsAskedAbout(world.bosTabletAfterRenewing)
            world.bosTablet.get("/me").expect(401)
        }

        @Test
        fun `somebody who was at the provider meanwhile gets in`() {
            val back = world.cleo.comeBack(server.anonymous())
            val session = world.cleo.finish(server.anonymous(), world.cleo.code(back)).expect(200)

            assertThat(session.json.get("user").get("username").asString()).isEqualTo("cleo")
        }

        @Test
        fun `an app that had the code from the provider gets its session`() {
            val session = world.dina.finish(server.anonymous(), world.dinasCode).expect(200)
            val dina = server.anonymous().withKey(session.text("key"))

            assertThat(session.json.get("user").get("username").asString()).isEqualTo("dina")
            // The provider's token was saved beside the code, locked with it.
            checkThatTheProviderIsAskedAbout(dina)
        }

        @Test
        fun `an administrator is still in the backoffice`() {
            world.idasBrowser.getAt("/backoffice").expect(200)
        }

        @Test
        fun `a form from before the update can be sent`() {
            val form = "Content-Type" to "application/x-www-form-urlencoded"
            val body = "_csrf=${world.formToken}".toByteArray()

            world.idasOtherBrowser.send("POST", "/backoffice/sign-out", body, form).expect(303)

            world.idasOtherBrowser.getAt("/backoffice").expect(303)
        }

        private fun checkThatTheProviderIsAskedAbout(client: Client) {
            val asked = provider.askedAgain.size
            val id = currentSession(client)
            val token = server.database.value("SELECT refresh_token FROM session WHERE id = ?", id)
            assertThat(token).isNotNull()
            server.database.update("UPDATE session SET ask_at = 1 WHERE id = ?", id)

            server.waitUntil("the next token is saved") {
                client.get("/me").expect(200)
                server.database.value("SELECT refresh_token FROM session WHERE id = ?", id) != token
            }
            assertThat(provider.askedAgain).hasSize(asked + 1)
            assertThat(provider.badRefreshTokens).isEmpty()
            client.get("/me").expect(200)
        }

        private fun currentSession(client: Client): String =
            client.get("/me/sessions").expect(200).json.get("sessions")
                .single { it.get("current").asBoolean() }
                .get("id")
                .asString()
    }

    @Nested
    @Order(4)
    inner class LifeGoesOn {

        @Test
        fun `a phone gets the one card that changed`() {
            val changed = MossHollow.fernling + ("rarity" to "Rare")

            world.deliverer.deliver("/ingest/cards", listOf(MossHollow.pebblit, changed)).expect(200)
            val changes = world.anna
                .get("/changes/cards?language=en&cursor=${world.englishCardCursor}")
                .expect(200)
                .json

            assertThat(changes.get("cards").values().map { it.get("id").asString() }).containsExactly("en/moss1-002")
            assertThat(changes.get("sets")).isEmpty()
        }

        @Test
        fun `a phone gets the prices and the values of a new day`() {
            val prices = listOf(
                MossHollow.price("en/moss1-001", market = 200, low = 100),
                MossHollow.price("en/moss1-002", low = 5),
                // The first price of this version, which gets a number of its own.
                MossHollow.price("en/moss1-002", "reverse", market = 77),
            )

            world.deliverer.deliver(MossHollow.pricesAddress("2024-06-14"), prices).expect(200)
            server.waitUntilWorkedOut()
            val changes = world.anna.get("/changes/prices?cursor=${world.priceCursor}").expect(200).json
            val values = world.anna.get("/portfolio/values?cursor=$valueCursor").expect(200).json

            assertThat(both(changes.get("prices"), "card", "version"))
                .containsExactlyInAnyOrder("en/moss1-001 normal", "en/moss1-002 reverse")
            assertThat(both(values.get("days"), "source", "day")).containsExactly("cardmarket 2024-06-14")
        }

        private fun both(
            items: JsonNode,
            first: String,
            second: String,
        ): List<String> =
            items.values().map { it.get(first).asString() + " " + it.get(second).asString() }

        @Test
        fun `a copy from before the update can be changed`() {
            val change = PretendPortfolio.change(
                change = 50,
                copy = 101,
                condition = "mint",
                at = PretendPortfolio.noon(4),
            )

            val answer = world.anna.post(
                "/portfolio/sync",
                mapOf("cursor" to world.portfolioCursor, "changes" to listOf(change)),
            ).expect(200)

            val copies = answer.json.get("copies").values().map { it.get("id").asString() }
            assertThat(copies).containsExactly(PretendPortfolio.id(101))
        }

        @Test
        fun `a new picture takes the place of the old one`() {
            val new = Drawings.png(200)
            val old = Drawings.sha256(Drawings.jpeg(200))

            world.deliverer.deliverPictures(listOf("large:ja/koke1-001" to new)).expect(200)

            assertThat(world.anna.get("/images/ja/koke1-001/large").body).isEqualTo(new)
            assertThat(pictureFiles().keys).noneMatch { it.endsWith(old) }
        }

        @Test
        fun `fingerprints of a card from before the update are taken in and given out`() {
            val line = Fingerprints.line("en/moss1-001", Fingerprints.PEBBLIT)

            world.deliverer.deliver(Fingerprints.DELIVERY, listOf(line)).expect(200)
            val card = world.anna.get(Fingerprints.CHANGES).expect(200).json.get("cards").values().single()

            assertThat(card.get("card").asString()).isEqualTo("en/moss1-001")
            assertThat(card.get("fingerprints").values().map { it.asString() })
                .containsExactly(Fingerprints.data(Fingerprints.PEBBLIT))
        }

        @Test
        fun `what administrators do is added to the list`() {
            val before = server.database.value("SELECT MAX(number) FROM administrator_action") as Int

            world.keeper.post("/admin/sync-keys", mapOf("name" to "another")).expect(201)

            assertThat(server.database.value("SELECT MAX(number) FROM administrator_action")).isEqualTo(before + 1)
        }
    }

    private lateinit var rowsAfterTheStart: Map<String, List<Map<String, Any?>>>

    /**
     * As if the old version was stopped before it had worked everything out: the values, the totals and what the
     * backoffice searches in.
     */
    private fun leaveWork() {
        server.database.update("UPDATE portfolio_value_work SET from_day = 0, marks = marks + 1")
        server.database.update("UPDATE price_day_work SET todo = TRUE, marks = marks + 1")
        server.database.update("DELETE FROM card_index")
        // A sign-in has to be finished within minutes, and a slow machine can take that long to start the server.
        server.database.update("UPDATE oidc_attempt SET expires_at = expires_at + 3600000")
    }

    private fun waitUntilTheWorkIsDone() {
        server.waitUntilWorkedOut()
        server.waitUntil("the cards can be searched for") {
            server.database.value("SELECT COUNT(*) FROM card_index") == rowsBefore.getValue("card_index").size.toLong()
        }
        rowsAfterTheStart = rowsToCompare()
    }

    /**
     * Without the notes about when and how often something was worked out, without what [leaveWork] changes, and without
     * what a day is worth, which has a test of its own.
     */
    private fun rowsToCompare(): Map<String, List<Map<String, Any?>>> =
        StoredRows(server.database).byTable().mapValues { (table, rows) ->
            when (table) {
                "portfolio_value" -> rows.map { it - setOf("value", "from_prices", "from_cards", "rev") }
                "portfolio_value_work" -> rows.map { it - setOf("marks", "rev", "graded_rev") }
                "price_day_work" -> rows.map { it - setOf("marks", "done_at") }
                "oidc_attempt" -> rows.map { it - "expires_at" }
                else -> rows
            }
        }

    /** The path of each file in the data folder, and the checksum of its content. */
    private fun pictureFiles(): Map<String, String> {
        val folder: Path = server.dataFolder
        return Files.walk(folder).use { files ->
            files.filter { it.isRegularFile() }
                .toList()
                .associate { it.relativeTo(folder).toString() to Drawings.sha256(Files.readAllBytes(it)) }
        }
    }

    private fun checkThatPhonesGetNothing() {
        val anna = world.anna
        val cards = """"more":false,"sets":[],"cards":[],"removedSets":[],"removedCards":[]}"""
        val answers = mapOf(
            anna.get("/changes/cards?cursor=${world.cardCursor}") to """{"cursor":"${world.cardCursor}",$cards""",
            anna.get("/changes/cards?language=en&cursor=${world.englishCardCursor}") to
                """{"cursor":"${world.englishCardCursor}",$cards""",
            anna.get("/portfolio/values?cursor=$valueCursor") to
                """{"cursor":"$valueCursor","more":false,"days":[]}""",
            anna.post("/portfolio/sync", WorldBefore.NO_CHANGES + ("cursor" to world.portfolioCursor)) to
                """{"cursor":"${world.portfolioCursor}","more":false,"refused":[],"copies":[],"removed":[],""" +
                WorldBefore.NEW_IN_A_SYNC + "}",
        )
        for ((answer, expected) in answers) {
            assertThat(answer.text).describedAs(answer.request).isEqualTo(expected)
        }
        val prices = anna.get("/changes/prices?cursor=${world.priceCursor}").expect(200)
        assertThat(prices.text("cursor")).isEqualTo(world.priceCursor)
        assertThat(prices.json.get("prices")).isEmpty()
    }
}
