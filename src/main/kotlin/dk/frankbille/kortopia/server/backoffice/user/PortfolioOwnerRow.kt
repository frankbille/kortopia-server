package dk.frankbille.kortopia.server.backoffice.user

/** A user, and how many cards they have. Nothing here tells what the cards are or what they are worth. */
data class PortfolioOwnerRow(
    val id: String,
    val name: String,
    val isDisabled: Boolean,
    val activeAt: Long?,
    val devices: Long,
    val copies: Long,
) {

    constructor(person: PersonRow, copies: Long) : this(
        id = person.id,
        name = person.name,
        isDisabled = person.isDisabled,
        activeAt = person.activeAt,
        devices = person.devices,
        copies = copies,
    )
}
