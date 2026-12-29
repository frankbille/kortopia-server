package dk.frankbille.kortopia.server.synckey

/** The program that delivers, by its key. What a controller gets with `@AuthenticationPrincipal`. */
data class Deliverer(
    val syncKeyId: String,
    val syncKeyName: String,
    /** When its request came. */
    val requestedAt: Long,
)
