package dk.frankbille.kortopia.contract.world

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer

/**
 * Cards, prices and a portfolio with copies from before, between and after the days with prices. It waits after
 * each request that changes something, so the numbers of the changes are the same each time.
 */
object ValuedPortfolio {

    fun deliver(server: TestServer) {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        MossHollow.deliverPrices(deliverer)
        server.waitUntilWorkedOut()
    }

    fun fill(
        server: TestServer,
        phone: Client,
    ) {
        PhoneChanges.sync(
            phone,
            PhoneChanges.add(change = 1, copy = 1),
            PhoneChanges.add(change = 2, copy = 2, version = "reverse", at = PhoneChanges.JUNE_ELEVENTH_AT_NOON),
            // Its only price is the lowest offer.
            PhoneChanges.add(change = 3, copy = 3, card = "002", at = PhoneChanges.JUNE_TENTH_LATE_IN_THE_EVENING),
            // No source has a price for this card.
            PhoneChanges.add(change = 4, copy = 4, card = "099"),
            PhoneChanges.add(change = 5, copy = 5),
            PhoneChanges.add(change = 6, copy = 6, at = PhoneChanges.JUNE_TWENTIETH_AT_NOON),
            PhoneChanges.add(change = 7, copy = 7),
        ).expect(200)
        server.waitUntilWorkedOut()

        PhoneChanges.sync(
            phone,
            PhoneChanges.remove(change = 8, copy = 5),
            PhoneChanges.change(9, 7, "version" to "reverse", "at" to PhoneChanges.JUNE_TWELFTH_AT_NOON),
        ).expect(200)
        server.waitUntilWorkedOut()
    }
}
