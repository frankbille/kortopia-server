package dk.frankbille.kortopia.server.backoffice

/** What is asked for in an address. Without a value, it is left out. */
data class QueryParameter(
    val name: String,
    val value: String?,
)
