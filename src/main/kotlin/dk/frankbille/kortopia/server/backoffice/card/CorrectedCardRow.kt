package dk.frankbille.kortopia.server.backoffice.card

/** A corrected card, as a line in the list of all of them. */
data class CorrectedCardRow(
    val id: String,
    val name: String,
    val address: String,
    /** The titles of the corrected fields, such as "Name, Rarity". */
    val fieldsText: String,
    val updatedAt: Long,
    /** The titles of the corrections the source has caught up with; null when there are none. */
    val unneededText: String?,
    /** The titles of the corrections where the source says something new; null when there are none. */
    val sourceChangedText: String?,
)
