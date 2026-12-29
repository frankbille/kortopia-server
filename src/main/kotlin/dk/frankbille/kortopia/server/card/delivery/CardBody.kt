package dk.frankbille.kortopia.server.card.delivery

/** As stored in `card.body`, in this order: what the app gets, but for the pictures. */
data class CardBody(
    val id: String,
    val set: String,
    val name: String,
    val names: Map<String, String>?,
    val number: String,
    val printed: String?,
    val versions: List<String>,
    val illustrator: String?,
    val rarity: String?,
    val category: String?,
    val reprinted: Boolean,
    val stamped: Boolean,
)
