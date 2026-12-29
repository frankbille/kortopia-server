package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.web.StoredJson

data class CardSetsResponse(
    val sets: List<StoredJson>,
)
