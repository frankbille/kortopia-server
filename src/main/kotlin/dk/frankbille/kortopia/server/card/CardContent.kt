package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.web.StoredJson

/** What the lists of cards need of a card. */
class CardContent(
    private val body: String,
    private val smallImage: String?,
    private val largeImage: String?,
) {

    fun toJson() = StoredJson(cardJson(body, smallImage, largeImage))
}
