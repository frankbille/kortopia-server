package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.web.StoredJson

data class CardSetResponse(
    val set: StoredJson,
    val cards: List<StoredJson>,
)
