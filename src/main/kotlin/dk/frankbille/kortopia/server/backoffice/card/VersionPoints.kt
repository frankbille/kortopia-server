package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Origin
import dk.frankbille.kortopia.server.backoffice.PricePoint

/** All days of the prices of one version of a card, from one source. */
data class VersionPoints(
    val version: String,
    val origin: Origin,
    val points: List<PricePoint>,
)
