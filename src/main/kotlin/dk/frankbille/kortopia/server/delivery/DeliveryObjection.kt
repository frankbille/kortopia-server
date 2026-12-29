package dk.frankbille.kortopia.server.delivery

/** Why nothing of a delivery is saved. The names in small letters are part of the contract. */
enum class DeliveryObjection {
    STRICT,
    TOO_MANY_REFUSED,
    TOO_MANY_REMOVALS,
    ;

    val code: String = name.lowercase()
}
