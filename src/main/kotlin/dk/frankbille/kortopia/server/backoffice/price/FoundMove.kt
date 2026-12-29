package dk.frankbille.kortopia.server.backoffice.price

/** A series whose price is another than on an earlier day. */
data class FoundMove(
    val cardId: String,
    val version: String,
    val before: Int,
    val now: Int,
)
