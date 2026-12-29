package dk.frankbille.kortopia.server.serverinfo

data class ServerInfoResponse(
    val apiVersion: Int,
    val version: String,
    val signUp: Boolean,
    val publicCatalog: Boolean,
    val providers: List<ProviderResponse>,
)
