package dk.frankbille.kortopia.server.backoffice.card

/** One picture of a card. */
data class PictureRow(
    val size: String,
    val address: String,
    val kind: String,
    val bytes: Long,
    val width: Int,
    val height: Int,
    /** By the server, from the large one. */
    val isMade: Boolean,
    val changed: Long,
)
