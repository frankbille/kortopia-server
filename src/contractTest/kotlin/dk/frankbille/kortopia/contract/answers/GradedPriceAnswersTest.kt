package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.PhoneChanges
import dk.frankbille.kortopia.contract.world.Slabs
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/**
 * The prices for graded cards that a user gets, which cards the program that delivers is asked about, and what the
 * portfolio is worth with them. No prices are delivered after the start, so the tests don't disturb each other.
 */
class GradedPriceAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        MossHollow.deliverPrices(deliverer)
        Slabs.deliver(
            deliverer,
            "2024-06-10",
            Slabs.price(PEBBLIT, Slabs.PSA_9, market = 4200),
            Slabs.price(PEBBLIT, Slabs.PSA_10, market = 15_000),
            Slabs.price(PEBBLIT, Slabs.CGC_PRISTINE, market = 7000, low = 6000, version = "reverse"),
            Slabs.price(FERNLING, Slabs.CGC_PRISTINE, low = 900),
        )
        // The source no longer has one of them.
        Slabs.deliver(deliverer, "2024-06-11", Slabs.price(PEBBLIT, Slabs.PSA_10))
        phone = newPhone("astri", "Astri")
        PhoneChanges.sync(
            phone,
            PhoneChanges.add(change = 1, copy = 1) + ("grading" to Slabs.PSA_9),
            PhoneChanges.add(change = 2, copy = 2, version = "reverse"),
        ).expect(200)
        server.waitUntilWorkedOut()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `all prices of the user's cards come the first time, also one without amounts`() {
        kept.compare("portfolio/graded-prices", phone.get(Slabs.PRICES))
    }

    @Test
    fun `nothing comes when nothing is new`() {
        val cursor = phone.get(Slabs.PRICES).text("cursor")

        kept.compare("portfolio/graded-prices-nothing-new", phone.get("${Slabs.PRICES}?cursor=$cursor"))
    }

    @Test
    fun `they come in pages`() {
        val pages = Pages.oneByOne(phone, Slabs.PRICES)

        assertThat(pages).hasSize(3)
        kept.compare("portfolio/graded-prices-first-page", pages.first())
        kept.compare("portfolio/graded-prices-next-page", pages[1])
        kept.compare("portfolio/graded-prices-last-page", pages.last())
    }

    @Test
    fun `a user without copies gets none`() {
        val other = newPhone("bera", "Bera")

        kept.compare("portfolio/graded-prices-none", other.get(Slabs.PRICES))
    }

    /** The prices are older than the phone's cursor, and come all the same. */
    @Test
    fun `a copy that is added, graded or brought back later gets the prices at the next sync`() {
        val other = newPhone("cille", "Cille")
        PhoneChanges.sync(other, PhoneChanges.add(change = 11, copy = 11)).expect(200)
        var cursor = other.get(Slabs.PRICES).text("cursor")
        fun next(name: String) {
            val answer = other.get("${Slabs.PRICES}?cursor=$cursor").expect(200)
            kept.compare(name, answer)
            cursor = answer.text("cursor")
        }

        PhoneChanges.sync(other, PhoneChanges.add(change = 12, copy = 12, card = "002")).expect(200)
        next("portfolio/graded-prices-copy-added-later")

        PhoneChanges.sync(other, PhoneChanges.change(13, 12, "grading" to Slabs.CGC_PRISTINE)).expect(200)
        next("portfolio/graded-prices-copy-graded-later")

        PhoneChanges.sync(other, PhoneChanges.remove(change = 14, copy = 12)).expect(200)
        next("portfolio/graded-prices-copy-removed")

        PhoneChanges.sync(other, PhoneChanges.restore(change = 15, copy = 12)).expect(200)
        next("portfolio/graded-prices-copy-restored")
    }

    @Test
    fun `the list has each card and grade that somebody has, once and without who`() {
        val other = newPhone("disa", "Disa")
        PhoneChanges.sync(
            other,
            PhoneChanges.add(change = 21, copy = 21) + ("grading" to Slabs.PSA_9 + ("number" to "00000002")),
            PhoneChanges.add(change = 22, copy = 22) + ("grading" to Slabs.PSA_10),
            // Removed again, so it isn't asked about.
            PhoneChanges.add(change = 23, copy = 23, card = "002") + ("grading" to Slabs.PSA_10),
            PhoneChanges.remove(change = 24, copy = 23),
            // The server doesn't have this card.
            PhoneChanges.add(change = 25, copy = 25, card = "099") + ("grading" to Slabs.PSA_10),
        ).expect(200)

        kept.compare("delivery/graded-cards", deliverer.get(Slabs.LIST))
    }

    @Test
    fun `the days with the prices for graded copies have two currencies`() {
        kept.compare("portfolio/values-graded-prices", phone.get(Slabs.VALUES))
    }

    @Test
    fun `no days come when nothing is new`() {
        val cursor = phone.get(Slabs.VALUES).text("cursor")

        kept.compare("portfolio/values-graded-prices-nothing-new", phone.get("${Slabs.VALUES}&cursor=$cursor"))
    }

    @Test
    fun `a cursor is only good for the kind of days it came from`() {
        val graded = phone.get(Slabs.VALUES).text("cursor")
        val ordinary = phone.get("/portfolio/values").text("cursor")

        kept.compare("portfolio/values-cursor-of-graded", phone.get("/portfolio/values?cursor=$graded"))
        kept.compare("portfolio/values-graded-cursor-of-ordinary", phone.get("${Slabs.VALUES}&cursor=$ordinary"))
    }

    @Test
    fun `the limit is at least 1`() {
        kept.compare("portfolio/graded-prices-limit-zero", phone.get("${Slabs.PRICES}?limit=0"))
    }

    @Test
    fun `the limit is at most 10000`() {
        kept.compare("portfolio/graded-prices-limit-too-high", phone.get("${Slabs.PRICES}?limit=10001"))
    }

    @Test
    fun `the cursor must be one from the server`() {
        kept.compare("portfolio/graded-prices-bad-cursor", phone.get("${Slabs.PRICES}?cursor=moss"))
    }

    @Test
    fun `an expired cursor is refused`() {
        val cursor = phone.get(Slabs.PRICES).text("cursor")
        server.administrator().post("/admin/expire-cursors").expect(204)

        kept.compare("portfolio/graded-prices-cursor-expired", phone.get("${Slabs.PRICES}?cursor=$cursor"))
    }

    private fun newPhone(
        username: String,
        name: String,
    ): Client {
        val client = server.newUser(username)
        kept.callUser(client.get("/me").text("id"), name)
        return client
    }

    private companion object {

        const val PEBBLIT = "en/moss1-001"
        const val FERNLING = "en/moss1-002"
    }
}
