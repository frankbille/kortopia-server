package dk.frankbille.kortopia.server.provider

/** What the browser brings back from the provider. All of it can be made up. */
class ProviderAnswer(
    val state: String?,
    val code: String?,
    val error: String?,
    val issuer: String?,
)
