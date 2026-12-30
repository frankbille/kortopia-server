package dk.frankbille.kortopia.contract.upgrade

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptFile
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.ManyCards
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.PretendPortfolio
import java.nio.file.Files

/**
 * Fills a server over HTTP, as the program that delivers, phones and browsers do, and remembers what they have in their
 * hands when it is updated: keys, cookies, cursors and answers.
 */
class WorldBefore(
    private val server: TestServer,
    provider: PretendProvider,
) {

    val pictures = listOf(
        "large:en/moss1-001" to Drawings.png(120),
        "large:en/moss1-002" to Drawings.webp,
        "small:en/moss1-002" to Drawings.png(60, 100, 140),
        "large:ja/koke1-001" to Drawings.jpeg(200),
    )
    val deliverer: Client = server.newDeliverer()

    init {
        deliver()
        // A day such as the server saves when it has asked the bank.
        server.database.update(
            "INSERT INTO exchange_rate (day, rates) VALUES (?, ?), (?, ?)",
            19_884,
            """{"DKK":7.4601,"EUR":1,"USD":1.0751}""",
            19_885,
            """{"DKK":7.46,"EUR":1,"JPY":169,"USD":1.08}""",
        )
    }

    val keeper: Client = server.administrator()
    val anna: Client = server.newUser("anna")

    init {
        anna.post("/portfolio/import", PretendPortfolio.import).expect(200)
        anna.post("/portfolio/sync", mapOf("changes" to PretendPortfolio.everythingThatCanHappen)).expect(200)
        val withCapitals = PretendPortfolio.importWithLetters(PretendPortfolio.ID_IN_CAPITALS)
        anna.post("/portfolio/import", withCapitals).expect(200)
        server.waitUntilWorkedOut()
    }

    /** A tablet that has asked for a new key, and hasn't used it yet. */
    val annasTablet: Client = server.anonymous().signIn("anna", TestServer.PASSWORD, "Anna's tablet")
    val annasTabletAfterRenewing: Client = renewed(annasTablet)

    /** Bo signs in with the provider, which is asked about them again. */
    private val bo = PretendPerson("person-bo", "bo", "bo@example.org", groups = listOf("moss-friends"))
    val bosPhone: Client = ProviderSignIn(provider, bo).signIn(server.anonymous())
    val bosTablet: Client = ProviderSignIn(provider, bo).signIn(server.anonymous())
    val bosTabletAfterRenewing: Client = renewed(bosTablet)

    /** Two who are in the middle of signing in: one is at the provider, and the other's app has the code. */
    val cleo = ProviderSignIn(provider, PretendPerson("person-cleo", "cleo", groups = listOf("moss-friends")))
    val dina = ProviderSignIn(provider, PretendPerson("person-dina", "dina", groups = listOf("moss-friends")))
    val dinasCode: String

    init {
        cleo.start(server.anonymous())
        dinasCode = dina.codeFor(server.anonymous())
    }

    /** Ida is signed in to the backoffice in two browsers. One of them shows a page with a form. */
    private val ida = PretendPerson("person-ida", "ida", "ida@example.org", groups = listOf("moss-keepers"))
    val idasBrowser: Client = BackofficeSignIn.signIn(server.anonymous(), provider, ida)
    val idasOtherBrowser: Client = BackofficeSignIn.signIn(server.anonymous(), provider, ida)
    val formToken: String = Regex("""name="_csrf" value="([^"]+)"""")
        .find(idasOtherBrowser.getAt("/backoffice/keys").expect(200).text)!!
        .groupValues[1]

    /** Cursors of phones that have everything. */
    val cardCursor: String = anna.get("/changes/cards").text("cursor")
    val englishCardCursor: String = anna.get("/changes/cards?language=en").text("cursor")
    val priceCursor: String = anna.get("/changes/prices").text("cursor")
    val valueCursor: String = anna.get("/portfolio/values").text("cursor")
    val portfolioCursor: String = anna.post("/portfolio/sync", NO_CHANGES).text("cursor")

    /**
     * What is asked for before the update and after it. The value of the days isn't here: a worn copy has been worth less
     * since a later version, and [UpgradeTest] says what they become.
     */
    val remembered: List<RememberedAnswer> =
        ANNA_READS.map { RememberedAnswer(anna, it) } +
            restOf("/changes/cards", 2) +
            restOf("/changes/cards", 100) +
            restOf("/changes/cards?language=en&language=ja", 30) +
            restOf("/changes/prices", 1) +
            restOfPortfolio() +
            pictureAddresses().map { RememberedAnswer(anna, it) } +
            ManyCards.cards.indices.step(20).map { RememberedAnswer(anna, "/cards/en/many1-%03d".format(it)) } +
            RememberedAnswer(anna, "/portfolio/sync", NO_CHANGES, NEW_IN_A_SYNC) +
            RememberedAnswer(anna, "/prices/lookup", mapOf("ids" to listOf("en/moss1-001"))) +
            listOf("/ingest/sets", "/ingest/cards", "/ingest/images").map { RememberedAnswer(deliverer, it) } +
            listOf("/admin/users", "/admin/sync-keys").map { RememberedAnswer(keeper, it) }

    private fun deliver() {
        MossHollow.deliverCards(deliverer)
        deliver("/ingest/sets", listOf(ManyCards.set, GONE_SET))
        deliver("/ingest/cards", ManyCards.cards + GONE_CARD)
        deliver("/ingest/cards", listOf(removed(GONE_CARD)))
        deliver("/ingest/sets", listOf(removed(GONE_SET)))
        MossHollow.deliverPrices(deliverer)
        // So much higher than the day before that the backoffice shows it.
        val jump = listOf(MossHollow.price("en/moss1-001", market = 9_000))
        deliver(MossHollow.pricesAddress("2024-06-12", "tcgplayer", "USD"), jump)
        deliverer.deliverPictures(pictures).expect(200)
        server.waitUntilWorkedOut()
    }

    private fun deliver(
        path: String,
        lines: List<Any>,
    ) {
        val answer = deliverer.deliver(path, lines).expect(200)
        check(answer.json.get("refusedCount").asInt() == 0) { answer.text }
    }

    private fun renewed(client: Client): Client =
        client.withKey(client.post("/auth/renew").expect(200).text("key"))

    /** A phone has the first page, and gets the rest after the update. */
    private fun restOf(
        path: String,
        limit: Int,
    ): RememberedAnswer {
        val separator = if ('?' in path) "&" else "?"
        val cursor = anna.get("$path${separator}limit=$limit").expect(200).text("cursor")
        return RememberedAnswer(anna, "$path${separator}cursor=$cursor")
    }

    private fun restOfPortfolio(): RememberedAnswer {
        val first = anna.post("/portfolio/sync", NO_CHANGES + ("limit" to 2)).expect(200)
        val rest = NO_CHANGES + ("cursor" to first.text("cursor"))
        return RememberedAnswer(anna, "/portfolio/sync", rest, NEW_IN_A_SYNC)
    }

    private fun pictureAddresses(): List<String> =
        listOf("en/moss1-001", "en/moss1-002", "ja/koke1-001").flatMap { card ->
            anna.get("/cards/$card").json.get("images").properties().flatMap { (size, version) ->
                listOf("/images/$card/$size?v=${version.asString()}", "/images/$card/$size")
            }
        }

    companion object {

        val NO_CHANGES = mapOf<String, Any>("changes" to emptyList<Any>())

        private const val CONDITION_SHARES =
            """"conditionShares":{"mint":100,"near-mint":100,"excellent":90,"good":75,""" +
                """"light-played":55,"played":40,"poor":30}"""

        /** As it is kept, but on one line, as the server writes it. */
        private val gradingCompanies =
            Files.readAllLines(KeptFile.FOLDER.resolve("grading-companies.txt"))
                .joinToString("") { it.trim().replaceFirst("\": ", "\":") }

        /** What later versions have put last in the answer of a sync. */
        val NEW_IN_A_SYNC = "$CONDITION_SHARES,$gradingCompanies"

        val GONE_SET = mapOf("id" to "en/gone1", "name" to "Gone Glade")
        val GONE_CARD = mapOf("id" to "en/gone1-001", "set" to "en/gone1", "name" to "Lost Leaf", "number" to "1")

        fun removed(line: Map<String, Any>): Map<String, Any?> =
            mapOf("id" to line["id"], "removed" to true)

        private val ANNA_READS = listOf(
            "/me",
            "/me/sessions",
            "/changes/cards",
            "/changes/prices",
            "/sets",
            "/sets?language=ja&language=en",
            "/sets/en/moss1",
            "/sets/en/many1",
            "/sets/en/moss1/prices",
            "/cards/en/moss1-001",
            "/cards/en/moss1-002",
            "/cards/${MossHollow.ODD_ONE_IN_AN_ADDRESS}",
            "/cards/en/moss1-001/prices",
            "/cards/en/moss1-001/prices/history?from=2024-01-01",
            "/rates",
            "/rates/history",
        )
    }
}
