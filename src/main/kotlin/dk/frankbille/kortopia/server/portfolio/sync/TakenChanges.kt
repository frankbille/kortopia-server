package dk.frankbille.kortopia.server.portfolio.sync

/** What became of the changes, apart from what the rows themselves say. */
class TakenChanges(
    val refused: List<RefusedChange>,
    /** Copies that were sent although they are removed, or have moved to another user. */
    val stillRemovedIds: List<String>,
) {

    companion object {

        val NONE = TakenChanges(emptyList(), emptyList())
    }
}
