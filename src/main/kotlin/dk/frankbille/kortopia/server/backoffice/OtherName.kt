package dk.frankbille.kortopia.server.backoffice

/** What something is called in another language. [language] is the name of it in English. */
data class OtherName(
    val language: String,
    val name: String,
)
