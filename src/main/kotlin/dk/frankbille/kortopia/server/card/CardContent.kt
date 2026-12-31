package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.web.StoredJson

/** What the lists of cards need of a card. */
class CardContent(
    val id: String,
    val body: String,
    val smallImage: String?,
    val largeImage: String?,
) {

    fun toJson() = StoredJson(cardJson(body, smallImage, largeImage))

    fun withBody(newBody: String) = CardContent(id, newBody, smallImage, largeImage)
}
