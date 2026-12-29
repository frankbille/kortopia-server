package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.Gap

/** One language on the page with everything that is missing. */
data class MissingRow(
    val language: String,
    val pictures: Gap,
    val prices: Gap,
    val emptySets: Long,
    val removed: Long,
)
