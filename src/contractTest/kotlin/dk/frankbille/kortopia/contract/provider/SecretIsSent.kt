package dk.frankbille.kortopia.contract.provider

/** How a client shows a provider that it is itself. A provider says in its description which it wants. */
enum class SecretIsSent(
    val method: String,
) {

    IN_HEADER("client_secret_basic"),
    IN_FORM("client_secret_post"),

    /** The client has no secret, and only says who it is. */
    NEVER("none"),
}
