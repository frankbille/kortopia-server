package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.exceptions.ErrorCode.INVALID

/** Why one line of a delivery isn't taken in. The names in small letters are part of the contract. */
enum class LineErrorCode {
    DUPLICATE,
    INVALID,
    NOT_AN_IMAGE,
    SET_HAS_CARDS,
    TOO_LONG,
    UNKNOWN_CARD,
    UNKNOWN_SET,
    ;

    val code: String = name.lowercase()
}
