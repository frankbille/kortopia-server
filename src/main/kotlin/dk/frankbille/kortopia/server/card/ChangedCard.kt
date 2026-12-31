package dk.frankbille.kortopia.server.card

/** A card that changed, as it was delivered, before any correction is applied to it. */
class ChangedCard(
    val revision: Long,
    val id: String,
    val body: String,
    val isRemoved: Boolean,
    val smallImage: String?,
    val largeImage: String?,
)
