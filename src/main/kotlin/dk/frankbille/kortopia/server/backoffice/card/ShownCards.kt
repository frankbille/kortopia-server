package dk.frankbille.kortopia.server.backoffice.card

/** Which cards of a set are shown. The keys are in the address. */
enum class ShownCards(
    val key: String?,
    val title: String,
) {
    ALL(null, "All"),
    NO_PICTURE("no-picture", "Without a picture"),
    NO_PRICE("no-price", "Without a price"),
}
