package dk.frankbille.kortopia.server.backoffice

/** A card as a line in a list, which the page of one card has too. */
data class CardRow(
    val id: String,
    val name: String,
    val number: String,
    val printed: String?,
    val versions: List<VersionPrice>,
    val picture: String?,
    val set: String,
    val setName: String,
    val references: List<CardReference>,
    val changed: Long,
    val isRemoved: Boolean,
) {

    val address
        get() = PageAddresses.card(id)

    val setAddress
        get() = PageAddresses.set(set)

    val language
        get() = id.substringBefore('/')
}
