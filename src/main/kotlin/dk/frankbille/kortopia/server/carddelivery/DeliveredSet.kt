package dk.frankbille.kortopia.server.carddelivery

/** A checked line. */
class DeliveredSet(
    val id: String,
    /** Null says that the set is removed. */
    val body: String?,
)
