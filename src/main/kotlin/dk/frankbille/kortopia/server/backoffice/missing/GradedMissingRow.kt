package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.CardRow

/** A card and a grade that has no price. Nothing here says who has it, how many, or since when. */
data class GradedMissingRow(
    val card: CardRow,
    val version: String,
    val grade: String,
)
