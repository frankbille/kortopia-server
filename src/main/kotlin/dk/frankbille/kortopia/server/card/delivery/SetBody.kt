package dk.frankbille.kortopia.server.card.delivery

/** As stored in `card_set.body`, in this order: what the app gets. */
data class SetBody(
    val id: String,
    val language: String,
    val name: String,
    val names: Map<String, String>?,
    val series: String?,
    val code: String?,
    val releaseDate: String?,
    val official: Long?,
)
