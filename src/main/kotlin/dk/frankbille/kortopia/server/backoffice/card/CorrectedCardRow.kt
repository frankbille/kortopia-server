package dk.frankbille.kortopia.server.backoffice.card

/** A corrected card, as a line in the list of all of them. */
data class CorrectedCardRow(
    val id: String,
    val name: String,
    val address: String,
    /** The titles of the corrected fields, such as "Name, Rarity". */
    val fieldsText: String,
    val updatedAt: Long,
    /** The source says the same as all the corrections now, so they are no longer needed. */
    val isRedundant: Boolean,
)
