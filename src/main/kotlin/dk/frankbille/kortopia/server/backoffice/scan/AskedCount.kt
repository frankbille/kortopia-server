package dk.frankbille.kortopia.server.backoffice.scan

/** Scans where it asked, and it is known which card it was. */
data class AskedCount(
    val known: Long,
    /** The right one was the most alike. */
    val rightFirst: Long,
    /** The right one wasn't among those to choose between, or not even considered. */
    val rightNowhere: Long,
    /** How many different cards they are of. */
    val cards: Long,
)
