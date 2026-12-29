package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.backoffice.Origin

data class PortfolioValueRow(
    val origin: Origin,
    val value: String,
    val unpriced: String,
)
