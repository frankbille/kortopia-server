package dk.frankbille.kortopia.server.delivery

/** The names in small letters are in the database. */
enum class DeliveryKind {
    SETS,
    CARDS,
    PRICES,
    IMAGES,
    ;

    val id: String = name.lowercase()
}
