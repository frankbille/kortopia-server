package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.web.StoredJson

data class CardsResponse(
    val cards: List<StoredJson>,
)
