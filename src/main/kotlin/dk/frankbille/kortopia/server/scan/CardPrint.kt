package dk.frankbille.kortopia.server.scan

/** The fingerprints of a card, one after the other. */
class CardPrint(
    val cardId: String,
    val content: ByteArray,
)
