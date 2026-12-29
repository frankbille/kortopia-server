package dk.frankbille.kortopia.server.feed

/** How far somebody has read: everything before the change [revision], and of that change everything up to [key]. */
data class Position(
    val revision: Long,
    val key: String,
) {

    companion object {

        val START = Position(0, "")

        /** Everything up to and with the change [lastRevision] has been read. */
        fun after(lastRevision: Long) = Position(lastRevision + 1, "")
    }
}
