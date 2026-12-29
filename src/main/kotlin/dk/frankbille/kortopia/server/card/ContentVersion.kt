package dk.frankbille.kortopia.server.card

/** Is another when any of the rows is, also when one was removed. */
class ContentVersion(
    private val lastRevision: Long,
    private val rowCount: Long,
    private val lastUpdatedAt: Long,
) {

    override fun toString() = "$lastRevision.$rowCount.$lastUpdatedAt"
}
