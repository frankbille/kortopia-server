package dk.frankbille.kortopia.contract.provider

/** What the [PretendProvider] answers when it has trouble. */
data class ProviderFailure(
    val status: Int,
    val error: String,
)
