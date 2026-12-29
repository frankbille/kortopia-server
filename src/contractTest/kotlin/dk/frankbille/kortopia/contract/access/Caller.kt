package dk.frankbille.kortopia.contract.access

/** Who asks, in the table of who may do what. */
enum class Caller(
    val title: String,
    val hasSession: Boolean = false,
) {

    NOBODY("nobody"),
    WRONG_KEY("a wrong key"),
    USER("a user", hasSession = true),
    ADMINISTRATOR("an administrator", hasSession = true),
    SYNC_KEY("a sync key"),
}
