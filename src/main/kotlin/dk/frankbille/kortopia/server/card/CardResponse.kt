package dk.frankbille.kortopia.server.card

import com.fasterxml.jackson.annotation.JsonRawValue
import com.fasterxml.jackson.annotation.JsonValue

/** A card with all that is known of it. The answer is the card itself, as it is given out. */
data class CardResponse(
    @get:JsonValue
    @get:JsonRawValue
    val json: String,
)
