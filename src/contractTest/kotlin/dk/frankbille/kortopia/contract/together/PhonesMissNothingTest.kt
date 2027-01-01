package dk.frankbille.kortopia.contract.together

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Fingerprints
import dk.frankbille.kortopia.contract.world.ManyCards
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.PretendPortfolio
import dk.frankbille.kortopia.contract.world.Slabs
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Phones get what is new while more is on its way. Afterwards they have exactly what a phone gets that begins from
 * nothing: a change that a phone was told it had already, and hadn't, would never reach it.
 */
class PhonesMissNothingTest {

    private val server = TestServer()
    private val deliverer = server.newDeliverer()
    private val anna = server.newUser("anna")

    @BeforeAll
    fun fill() {
        MossHollow.deliverCards(deliverer)
        MossHollow.deliverPrices(deliverer)
        Slabs.deliver(deliverer, MossHollow.FIRST_DAY, *gradedPrices(4000).toTypedArray())
        deliverer.deliver("/ingest/sets", listOf(ManyCards.set)).expect(200)
        deliverer.deliver("/ingest/cards", (0 until CARDS).map { card(it, "at first") }).expect(200)
        anna.post("/portfolio/import", PretendPortfolio.import).expect(200)
        deliverer.deliver(Fingerprints.DELIVERY, FINGERPRINTED.map { fingerprint(it, 1) }).expect(200)
        server.waitUntilWorkedOut()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `phones that ask all the time while everything changes`() {
        val phones = listOf(3, 10, 500).map { Phone(anna, limit = it) }
        val left = AtomicInteger(WRITERS)
        fun writer(work: (Int) -> Unit): () -> Unit = {
            try {
                (1..ROUNDS).forEach(work)
            } finally {
                left.decrementAndGet()
            }
        }

        AtTheSameTime.all(
            writer(::deliverManyCards),
            writer(::deliverFewCards),
            writer(::deliverPrices),
            writer(::deliverFingerprints),
            writer(::changePortfolioOnTheTablet),
            writer(::changePortfolioOnTheComputer),
            writer(::deliverGradedPrices),
            writer(::sellAndBuyBackOnTheWeb),
            *phones.map { phone ->
                {
                    while (left.get() > 0) {
                        phone.syncAll()
                    }
                }
            }.toTypedArray(),
        )
        server.waitUntilWorkedOut()

        val everything = Phone(anna).also { it.syncAll() }.contents()
        assertThat(everything.getValue("cards")).hasSize(MossHollow.cards.size + CARDS * 19 / 20)
        // Also the card that came and went.
        assertThat(everything.getValue("copies")).hasSize(3 + ROUNDS + 1)
        assertThat(everything.getValue("gradedPrices")).isNotEmpty()
        assertThat(everything.getValue("gradedValues").values).anyMatch { "slabsales" in it }
        assertThat(everything.getValue("fingerprints")).hasSize(FINGERPRINTED.size * 9 / 10)
        for (phone in phones) {
            phone.syncAll()
            for ((what, contents) in phone.contents()) {
                assertThat(contents).describedAs(what).isEqualTo(everything[what])
            }
        }
    }

    /**
     * One delivery takes long to save, and a small one comes meanwhile. A phone that asks in between may not be told
     * that it has everything up to the second one, as it would then never get the first.
     */
    @Test
    fun `cards of a slow delivery`() {
        checkThatNothingIsMissed(
            lock = "SELECT 1 FROM card WHERE id = 'en/many1-007' FOR UPDATE",
            slow = { deliverer.deliver("/ingest/cards", (5..9).map { card(it, "slow") }).expect(200) },
            quick = { deliverer.deliver("/ingest/cards", listOf(card(11, "quick"))).expect(200) },
            sync = Phone::syncCards,
        )
    }

    @Test
    fun `prices of a slow delivery`() {
        val otherSource = MossHollow.pricesAddress(MossHollow.LAST_DAY, "tcgplayer", "USD")

        checkThatNothingIsMissed(
            lock = """
                SELECT 1 FROM price_series
                WHERE card_id = 'en/moss1-001' AND version = 'normal' AND source = 'cardmarket'
                FOR UPDATE
            """.trimIndent(),
            slow = { deliverer.deliver(MossHollow.pricesAddress("2024-06-20"), prices(777)).expect(200) },
            quick = { deliverer.deliver(otherSource, prices(888)).expect(200) },
            sync = Phone::syncPrices,
        )
    }

    @Test
    fun `graded prices of a slow delivery`() {
        val quick = listOf(Slabs.price("en/moss1-001", Slabs.PSA_9, market = 888))

        checkThatNothingIsMissed(
            lock = """
                SELECT 1 FROM graded_price_series
                WHERE card_id = 'en/moss1-001' AND company = 'psa' AND grade = '9' AND source = 'slabsales'
                FOR UPDATE
            """.trimIndent(),
            slow = { Slabs.deliver(deliverer, "2024-06-20", *gradedPrices(777).toTypedArray()) },
            quick = { deliverer.deliver(Slabs.address("2024-06-20", "gradebook", "EUR"), quick).expect(200) },
            sync = {
                it.syncPortfolio()
                it.syncGradedPrices()
            },
        )
    }

    @Test
    fun `fingerprints of a slow delivery`() {
        val slow = listOf(5, 7, 9).map { fingerprint(it, 100) }
        val quick = listOf(fingerprint(11, 101))

        checkThatNothingIsMissed(
            lock = "SELECT 1 FROM card_fingerprint WHERE card_id = 'en/many1-007' FOR UPDATE",
            slow = { deliverer.deliver(Fingerprints.DELIVERY, slow).expect(200) },
            quick = { deliverer.deliver(Fingerprints.DELIVERY, quick).expect(200) },
            sync = Phone::syncFingerprints,
        )
    }

    @Test
    fun `slow changes to a portfolio`() {
        val berta = server.newUser("berta")
        val copies = (1..3).map { PretendPortfolio.add(change = it, copy = 700 + it) }
        berta.post("/portfolio/sync", mapOf("changes" to copies)).expect(200)
        val slow = (1..3).map { PretendPortfolio.change(change = 10 + it, copy = 700 + it, condition = "mint") }
        val quick = listOf(PretendPortfolio.add(change = 20, copy = 720))

        checkThatNothingIsMissed(
            client = berta,
            lock = "SELECT 1 FROM portfolio_copy WHERE id = '${PretendPortfolio.id(702)}' FOR UPDATE",
            slow = { berta.post("/portfolio/sync", mapOf("changes" to slow)).expect(200) },
            quick = { berta.post("/portfolio/sync", mapOf("changes" to quick)).expect(200) },
            sync = { it.syncPortfolio() },
        )
    }

    private fun checkThatNothingIsMissed(
        client: Client = anna,
        lock: String,
        slow: () -> Unit,
        quick: () -> Unit,
        sync: (Phone) -> Unit,
    ) {
        val phone = Phone(client).also(sync)
        val (first, second) = server.database.hold(lock).use {
            val first = AtTheSameTime.begin(slow)
            server.waitUntil("the slow one waits") { server.database.countWaiting() >= 1 }
            val second = AtTheSameTime.begin(quick)
            // Today it waits for the slow one. If it doesn't, it is done before this ends. Both are fine.
            runCatching { second.get(QUICK_ENOUGH, TimeUnit.MILLISECONDS) }
            sync(phone)
            first to second
        }
        first.get()
        second.get()

        sync(phone)
        val everything = Phone(client).also(sync)

        assertThat(phone.contents()).isEqualTo(everything.contents())
    }

    private fun deliverManyCards(round: Int) {
        // Some go away, and come back the next time.
        val lines = (0 until CARDS step 2).map { number ->
            if (number % 20 == round % 20) removed(number) else card(number, "many $round")
        }
        deliverer.deliver("/ingest/cards", lines).expect(200)
    }

    private fun deliverFewCards(round: Int) {
        repeat(4) { part ->
            deliverer.deliver("/ingest/cards", listOf(card(2 * part + 1, "few $round"))).expect(200)
        }
    }

    private fun deliverPrices(round: Int) {
        deliverer.deliver(MossHollow.pricesAddress("2024-07-%02d".format(round)), prices(1000 + round)).expect(200)
    }

    /** Each round changes them all, and takes some away that come back the next time. */
    private fun deliverFingerprints(round: Int) {
        val lines = FINGERPRINTED.mapIndexed { index, number ->
            if (index % 10 == round % 10) {
                Fingerprints.removed("en/many1-%03d".format(number))
            } else {
                fingerprint(number, round)
            }
        }
        deliverer.deliver(Fingerprints.DELIVERY, lines).expect(200)
    }

    private fun fingerprint(
        number: Int,
        round: Int,
    ): Map<String, Any> =
        Fingerprints.line("en/many1-%03d".format(number), 1000 * round + number)

    /** The days are among those of the ordinary prices. Now and then the source no longer has one of them. */
    private fun deliverGradedPrices(round: Int) {
        val lines = gradedPrices(4000 + round).mapIndexed { index, line ->
            if (index == round % 4) line - "market" else line
        }
        Slabs.deliver(deliverer, "2024-07-%02d".format(round), *lines.toTypedArray())
    }

    private fun gradedPrices(market: Int): List<Map<String, Any>> =
        listOf(
            Slabs.price("en/moss1-001", Slabs.PSA_9, market = market),
            Slabs.price("en/moss1-001", Slabs.PSA_10, market = market + 1),
            Slabs.price("en/moss1-002", Slabs.CGC_PRISTINE, market = market + 2),
            Slabs.price("en/moss1-002", Slabs.PSA_9, market = market + 3),
        )

    /**
     * The only copy of a card, which is graded: its card leaves the portfolio and comes back, and in the end it is
     * there.
     */
    private fun sellAndBuyBackOnTheWeb(round: Int) {
        val copy = 4000
        val changes = buildList {
            if (round == 1) {
                val add = PretendPortfolio.add(change = 40_000, copy = copy, card = PretendPortfolio.fernling)
                add(add + ("grading" to Slabs.CGC_PRISTINE))
            }
            add(PretendPortfolio.remove(change = 40_000 + 2 * round - 1, copy = copy, at = PretendPortfolio.noon(1)))
            add(PretendPortfolio.restore(change = 40_000 + 2 * round, copy = copy))
        }
        changes.forEach { anna.post("/portfolio/sync", mapOf("changes" to listOf(it))).expect(200) }
    }

    private fun prices(market: Int): List<Map<String, Any>> =
        listOf(
            MossHollow.price("en/moss1-001", market = market),
            MossHollow.price("en/moss1-001", "reverse", market = market + 1),
            MossHollow.price("en/moss1-002", low = market),
        )

    /** A copy is added, changed and removed. */
    private fun changePortfolioOnTheTablet(round: Int) {
        val copy = 2000 + round
        val changes = listOf(
            PretendPortfolio.add(change = 10 * copy, copy = copy, at = PretendPortfolio.noon(round)),
            PretendPortfolio.change(change = 10 * copy + 1, copy = copy, condition = "good"),
            PretendPortfolio.change(change = 10 * copy + 3, copy = copy) + ("grading" to Slabs.PSA_10),
            PretendPortfolio.remove(change = 10 * copy + 2, copy = copy, at = PretendPortfolio.noon(round + 1)),
        )
        changes.forEach { anna.post("/portfolio/sync", mapOf("changes" to listOf(it))).expect(200) }
    }

    private fun changePortfolioOnTheComputer(round: Int) {
        val add = PretendPortfolio.add(change = 3000 + round, copy = 3000 + round)
        // Graded when added, graded afterwards, or not at all.
        val change = if (round % 3 == 0) add + ("grading" to Slabs.PSA_9) else add
        anna.post("/portfolio/sync", mapOf("changes" to listOf(change))).expect(200)
        if (round % 3 == 1) {
            val grade = PretendPortfolio.change(change = 3500 + round, copy = 3000 + round) + ("grading" to Slabs.PSA_9)
            anna.post("/portfolio/sync", mapOf("changes" to listOf(grade))).expect(200)
        }
    }

    private fun card(
        number: Int,
        rarity: String,
    ): Map<String, Any> =
        mapOf(
            "id" to "en/many1-%03d".format(number),
            "set" to "en/many1",
            "name" to "Moss $number",
            "number" to "$number",
            "rarity" to rarity,
        )

    private fun removed(number: Int): Map<String, Any> =
        mapOf("id" to "en/many1-%03d".format(number), "removed" to true)

    private companion object {

        const val CARDS = 200
        const val ROUNDS = 12
        const val WRITERS = 8

        /** Cards that are never removed, as those with odd numbers aren't. */
        val FINGERPRINTED = (1..79 step 2).toList()

        /** Milliseconds, for a small delivery that doesn't have to wait for anything. */
        const val QUICK_ENOUGH = 1_500L
    }
}
