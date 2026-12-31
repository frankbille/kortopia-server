package dk.frankbille.kortopia.server.card

/** A version that a correction adds to what was delivered, with who added it and when. */
data class AddedVersion(
    val version: String,
    val who: String,
    val at: Long,
)
