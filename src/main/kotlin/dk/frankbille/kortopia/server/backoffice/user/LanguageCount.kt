package dk.frankbille.kortopia.server.backoffice.user

/** How many copies there are in one language. Without a language for cards the server doesn't have. */
data class LanguageCount(
    val language: String?,
    val copies: Long,
)
