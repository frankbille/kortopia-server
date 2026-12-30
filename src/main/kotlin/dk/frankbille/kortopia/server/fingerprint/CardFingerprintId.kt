package dk.frankbille.kortopia.server.fingerprint

import java.io.Serializable

data class CardFingerprintId(
    val method: String = "",
    val cardId: String = "",
) : Serializable
