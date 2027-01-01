package dk.frankbille.kortopia.contract.stored

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptFile
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.Fingerprints
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.PretendPortfolio
import dk.frankbille.kortopia.contract.world.Scans
import dk.frankbille.kortopia.contract.world.Slabs
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/**
 * What is in the database after everything has been done over HTTP: every table, row and value. What one version saves,
 * the next has to understand, and also the one before if an update has to be taken back.
 */
class StoredRowsTest {

    private val provider = PretendProvider(givesRefreshTokens = true)
    private val server = TestServer(
        settings = provider.settings() +
            BackofficeSignIn.settings +
            ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends"),
    )
    private val readable = ReadableRows()

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Test
    fun `everything is saved as it was`() {
        deliver()
        haveUsers()
        signInWithTheProvider()
        addProviderAndTakeItAway()
        beginToSignIn()
        server.waitUntilWorkedOut()

        KeptFile("rows").compare(readable.text(StoredRows(server.database)))
    }

    private fun deliver() {
        readable.call(provider.issuer, "the provider")
        val deliverer = server.newDeliverer()
        readable.call(deliverer.key, "the sync key")
        MossHollow.deliverCards(deliverer)
        MossHollow.deliverPrices(deliverer)
        // So much higher than the day before that the backoffice shows it.
        val jump = listOf(MossHollow.price("en/moss1-001", market = 9_000))
        deliverer.deliver(MossHollow.pricesAddress("2024-06-12", "tcgplayer", "USD"), jump).expect(200)
        val pictures = listOf(
            "large:en/moss1-001" to Drawings.png(120),
            "small:en/moss1-002" to Drawings.png(60, 100, 140),
        )
        deliverer.deliverPictures(pictures).expect(200)
        val made = server.database.value("SELECT sha256 FROM card_image WHERE derived") as String
        readable.callPicture(made, "the small picture that the server made")
        val gone = mapOf("id" to "en/fern1", "removed" to true)
        val refused = mapOf("id" to "en/unknown-1", "set" to "en/unknown", "name" to "Lost Leaf", "number" to "1")
        deliverer.deliver("/ingest/sets", listOf(gone)).expect(200)
        // At most a tenth may be refused.
        val others = (10..14).map { MossHollow.fernling + mapOf("id" to "en/moss1-0$it", "number" to "0$it") }
        deliverer.deliver("/ingest/cards", MossHollow.cards + others + refused).expect(200)
        deliverer.deliver("/ingest/cards", listOf(refused)).expect(422)
        server.database.update(
            "INSERT INTO exchange_rate (day, rates) VALUES (?, ?)",
            19_885,
            """{"DKK":7.46,"EUR":1,"USD":1.08}""",
        )
        deliverFingerprints(deliverer)
        deliverGradedPrices(deliverer)
    }

    /** For copies that a user gets below. One of the prices is gone the day after. */
    private fun deliverGradedPrices(deliverer: Client) {
        Slabs.deliver(
            deliverer,
            MossHollow.FIRST_DAY,
            Slabs.price("en/moss1-001", mapOf("company" to "psa", "grade" to "8.5"), market = 4200, low = 4000),
            Slabs.price("en/moss1-001", Slabs.CGC_PRISTINE, market = 7000),
        )
        Slabs.deliver(deliverer, MossHollow.SECOND_DAY, Slabs.price("en/moss1-001", Slabs.CGC_PRISTINE))
    }

    /** One card has had its fingerprint taken away again. */
    private fun deliverFingerprints(deliverer: Client) {
        Fingerprints.pictures().forEach { (checksum, name) -> readable.callPicture(checksum, name) }
        Fingerprints.deliver(deliverer)
        deliverer.deliver(Fingerprints.DELIVERY, listOf(Fingerprints.removed("ja/koke1-001"))).expect(200)
    }

    private fun haveUsers() {
        val keeper = server.administrator()
        readable.call(keeper.key, "the keeper's key")
        val anna = server.newUser("anna")
        readable.call(anna.key, "Anna's key")
        readable.call(anna.get("/me").text("id"), "Anna's id")
        readable.call(keeper.get("/me").text("id"), "the keeper's id")
        anna.post("/portfolio/import", PretendPortfolio.import).expect(200)
        // The values get their numbers when they are worked out, so that is done one thing at a time.
        server.waitUntilWorkedOut()
        anna.post("/portfolio/sync", mapOf("changes" to PretendPortfolio.everythingThatCanHappen)).expect(200)
        sendScans(anna)
        val renewed = anna.post("/auth/renew").expect(200).text("key")
        readable.call(renewed, "Anna's renewed key")
    }

    /**
     * One from before they deleted their scans, which leaves a new collection. After that one that was corrected,
     * with a replay of it, and one that nobody has said anything about.
     */
    private fun sendScans(phone: Client) {
        phone.post("/me/scans", Scans.scans(Scans.scan(1))).expect(200)
        phone.delete("/me/scans").expect(200)
        val scan = Scans.scan(2)
        phone.post("/me/scans", Scans.scans(scan, Scans.asked(3), collection = 2)).expect(200)
        val corrected = scan + mapOf("revision" to 2, "truth" to "corrected", "rightCard" to Scans.FERNLING)
        phone.post("/me/scans", Scans.scans(corrected, collection = 2)).expect(200)
        phone.post("/me/scans/replays", Scans.replays(Scans.replay(2), collection = 2)).expect(200)
    }

    /** Mira could sign in with the provider, and an administrator takes that away. */
    private fun addProviderAndTakeItAway() {
        val mira = server.newUser("mira")
        val id = mira.get("/me").text("id")
        readable.call(id, "Mira's id")
        haveGradedCopies(mira)
        val person = PretendPerson("person-mira", "mira", groups = listOf("moss-friends"))
        val code = ProviderSignIn(provider, person).codeFor(server.anonymous())
        val request = mapOf(
            "code" to code,
            "verifier" to ProviderSignIn.VERIFIER,
            "password" to TestServer.PASSWORD,
        )
        mira.post("/me/identities", request).expect(200)
        server.administrator().delete("/admin/users/$id/identities").expect(204)
    }

    /** One with everything, that was another grade before, and one without the number. */
    private fun haveGradedCopies(phone: Client) {
        val graded = mapOf("company" to "psa", "grade" to "9", "number" to "00000001")
        val changes = listOf(
            PretendPortfolio.add(change = 1, copy = 201, condition = "good") + ("grading" to graded),
            PretendPortfolio.add(change = 2, copy = 202) +
                ("grading" to mapOf("company" to "cgc", "grade" to "pristine-10")),
            PretendPortfolio.change(change = 3, copy = 201, at = PretendPortfolio.noon(1)) +
                ("grading" to graded + ("grade" to "8.5")),
        )
        phone.post("/portfolio/sync", mapOf("changes" to changes)).expect(200)
        server.waitUntilWorkedOut()
    }

    private fun signInWithTheProvider() {
        val bo = PretendPerson("person-bo", "bo", "bo@example.org", groups = listOf("moss-friends"))
        val phone = ProviderSignIn(provider, bo).signIn(server.anonymous())
        readable.call(phone.key, "Bo's key")
        readable.call(phone.get("/me").text("id"), "Bo's id")
        val renewed = phone.post("/auth/renew").expect(200).text("key")
        readable.call(renewed, "Bo's renewed key")
        val ida = PretendPerson("person-ida", "ida", "ida@example.org", groups = listOf("moss-keepers"))
        val browser = BackofficeSignIn.signIn(server.anonymous(), provider, ida)
        readable.call(browser.cookie, "the key in Ida's cookie")
    }

    /** One is still at the provider, and the other's app has the code. */
    private fun beginToSignIn() {
        val cleo = ProviderSignIn(provider, PretendPerson("person-cleo", "cleo", groups = listOf("moss-friends")))
        cleo.start(server.anonymous())
        callAttempt(cleo, "Cleo")
        val dina = ProviderSignIn(provider, PretendPerson("person-dina", "dina", groups = listOf("moss-friends")))
        readable.call(dina.codeFor(server.anonymous()), "Dina's code")
        callAttempt(dina, "Dina")
    }

    private fun callAttempt(
        signIn: ProviderSignIn,
        name: String,
    ) {
        val state = PretendProvider.query(signIn.wayToProvider.substringAfter('?')).getValue("state")
        readable.call(state, "$name's state")
        readable.call(signIn.cookie.substringAfter('='), "$name's cookie")
    }
}
