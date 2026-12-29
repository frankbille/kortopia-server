package dk.frankbille.kortopia.server.card.delivery

/** `SetLine` in the contract. */
data class SetLine(
    val id: String? = null,
    val language: String? = null,
    val name: String? = null,
    val names: Map<String, String?>? = null,
    val series: String? = null,
    val code: String? = null,
    val releaseDate: String? = null,
    val official: Long? = null,
    val removed: Boolean? = null,
)
