package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.Paging

/** The graded cards without a price. */
data class GradedMissingPage(
    val rows: List<GradedMissingRow>,
    val paging: Paging,
)
