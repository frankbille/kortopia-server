package dk.frankbille.kortopia.server.key

/** Text that must never be in a log or an answer. */
class Secret(
    val value: String,
) {

    override fun toString() = "(secret)"
}
