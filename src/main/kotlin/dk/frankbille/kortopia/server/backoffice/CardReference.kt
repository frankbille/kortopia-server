package dk.frankbille.kortopia.server.backoffice

/** Which product at a source a card is. */
data class CardReference(
    val source: String,
    val id: String,
    val version: String?,
) {

    val text
        get() = "$source $id"
}
