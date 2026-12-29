package dk.frankbille.kortopia.server.delivery

/** What became of a delivery. */
data class DeliveryResult(
    /** Null when it was saved. */
    val objection: DeliveryObjection? = null,
    val added: Int = 0,
    val changed: Int = 0,
    val unchanged: Int = 0,
    val removed: Int = 0,
    val refusedCount: Int = 0,
    /** The first of those that were refused. */
    val refusedLines: List<RefusedLine> = emptyList(),
) {

    val isSaved: Boolean
        get() = objection == null
}
