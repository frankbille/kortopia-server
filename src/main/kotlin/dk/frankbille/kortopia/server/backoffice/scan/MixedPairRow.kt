package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.CardRow

data class MixedPairRow(
    val cards: List<CardRow>,
    val pair: MixedPair,
)
