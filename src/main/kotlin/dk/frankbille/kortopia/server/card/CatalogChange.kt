package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.web.StoredJson

/** A set or a card in `/changes/cards`. [json] is left out for one that is removed. */
class CatalogChange(
    val revision: Long,
    val isCard: Boolean,
    val id: String,
    val json: StoredJson?,
) {

    /** For `SELECT new` of a set. */
    constructor(revision: Long, id: String, body: String, isRemoved: Boolean) : this(
        revision = revision,
        isCard = false,
        id = id,
        json = if (isRemoved) null else StoredJson(body),
    )

    /** For `SELECT new` of a card. */
    constructor(
        revision: Long,
        id: String,
        body: String,
        isRemoved: Boolean,
        smallImage: String?,
        largeImage: String?,
    ) : this(
        revision = revision,
        isCard = true,
        id = id,
        json = if (isRemoved) null else StoredJson(cardJson(body, smallImage, largeImage)),
    )
}
