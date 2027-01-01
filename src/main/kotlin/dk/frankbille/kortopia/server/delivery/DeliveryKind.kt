package dk.frankbille.kortopia.server.delivery

/** The names in small letters are in the database. */
enum class DeliveryKind(
    /** One delivery takes many requests, which are remembered as one. */
    val isInParts: Boolean = false,
) {
    SETS,
    CARDS,
    PRICES,
    IMAGES(isInParts = true),
    FINGERPRINTS(isInParts = true),
    GRADED_PRICES,
    ;

    val id: String = name.lowercase()
}
