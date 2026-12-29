package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.PageAddresses

/** One version of a card, as it is named in a list. */
data class PricedCard(
    val id: String,
    val name: String,
    val number: String,
    val setName: String,
    val version: String,
) {

    val address
        get() = PageAddresses.card(id)

    val language
        get() = id.substringBefore('/')
}
