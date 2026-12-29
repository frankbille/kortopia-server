package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.synckey.Deliverer

/** A delivery that is being received. */
class IncomingDelivery(
    val kind: DeliveryKind,
    val deliverer: Deliverer,
) {

    /** What is in it, for a list. Only what has been checked. */
    var about: String? = null
    var isSaved = false
}
