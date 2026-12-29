package dk.frankbille.kortopia.server.card

import com.fasterxml.jackson.annotation.JsonRawValue
import com.fasterxml.jackson.annotation.JsonValue

/** A card with all that is known of it. The answer is the card itself, as it is stored. */
data class CardResponse(
    @get:JsonValue
    @get:JsonRawValue
    val json: String,
) {

    constructor(card: Card) : this(cardJson(card.body, card.smallImage, card.largeImage, card.details))
}
