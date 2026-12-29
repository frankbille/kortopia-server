package dk.frankbille.kortopia.server.feed

/** The number of a change that is being written. */
class Change(
    private val nextRevision: Long,
) {

    var isUsed = false
        private set

    /**
     * For every row that is written. A delivery that changes nothing never asks for it, and then no phone hears of it.
     */
    val revision: Long
        get() {
            isUsed = true
            return nextRevision
        }
}
