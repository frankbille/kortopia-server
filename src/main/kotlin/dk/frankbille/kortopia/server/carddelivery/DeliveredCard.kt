package dk.frankbille.kortopia.server.carddelivery

/** A checked line. */
class DeliveredCard(
    val id: String,
    /** Null says that the card is removed. */
    val content: DeliveredCardContent?,
)
