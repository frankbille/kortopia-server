package dk.frankbille.kortopia.server.card

/** A version that a correction adds to what was delivered, with who added it, when, and what the source had then. */
data class AddedVersion(
    val version: String,
    val who: String,
    val at: Long,
    /** The versions the source delivered when this was added; null when no baseline was kept. */
    val source: List<String>? = null,
)
