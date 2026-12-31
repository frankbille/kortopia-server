package dk.frankbille.kortopia.server.card.correction

/** What the form on the card page sends. Empty text means that the field is to be empty. */
data class CorrectionInput(
    val name: SubmittedField,
    val number: SubmittedField,
    val printed: SubmittedField,
    val rarity: SubmittedField,
    val illustrator: SubmittedField,
    val category: SubmittedField,
    val addVersion: String,
    /** The versions the page showed the source had, as a JSON array of their names. */
    val sourceVersions: String,
    /** The number of the correction as the page had it; 0 when there was none. */
    val seen: Long,
) {

    fun field(key: String): SubmittedField =
        when (key) {
            "name" -> name
            "number" -> number
            "printed" -> printed
            "rarity" -> rarity
            "illustrator" -> illustrator
            "category" -> category
            else -> throw CorrectionRefusedException("There is no field called '$key'")
        }
}
