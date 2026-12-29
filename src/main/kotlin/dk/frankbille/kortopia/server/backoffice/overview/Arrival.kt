package dk.frankbille.kortopia.server.backoffice.overview

/** When something of one kind last came. [at] is empty when that isn't known, and [otherwise] says why. */
data class Arrival(
    val what: String,
    val at: Long?,
    val otherwise: String,
)
