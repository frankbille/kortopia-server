package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Choice

/** The sources and languages to choose between, each only where there is more than one. */
data class SourceChoices(
    val origins: List<Choice>?,
    val languages: List<Choice>?,
)
