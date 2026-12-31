package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.card.LONGEST_NAME
import dk.frankbille.kortopia.server.card.LONGEST_NUMBER
import dk.frankbille.kortopia.server.card.LONGEST_PRINTED
import dk.frankbille.kortopia.server.card.LONGEST_RARITY

/** What the corrections section of the card page shows and takes. */
data class CardCorrections(
    val fields: List<CorrectableField>,
    val corrections: List<CorrectionRow>,
    /** The versions the source delivered, as text. */
    val deliveredVersions: String,
    /** The versions the source delivered, as a JSON array of names, for the form to carry back. */
    val deliveredVersionsJson: String,
    /** The number of the correction as the page has it; 0 when there is none. */
    val seen: Long,
    val saveAddress: String,
    val takeBackAddress: String,
    val listAddress: String,
) {

    val hasAny: Boolean
        get() = corrections.isNotEmpty()

    /** Whether some correction has the notice that the source says something new since it was kept. */
    val hasSourceNotice: Boolean
        get() = corrections.any { it.sourceNotice != null }

    companion object {

        /** The titles of the correctable fields, as the pages show them. */
        val FIELD_TITLES =
            mapOf(
                "name" to "Name",
                "number" to "Number",
                "printed" to "On the card",
                "rarity" to "Rarity",
                "illustrator" to "Illustrator",
                "category" to "Category",
                "versions" to "Versions",
            )

        /** The longest text a field may have, the same as a delivery allows. */
        val LONGEST_OF =
            mapOf(
                "name" to LONGEST_NAME,
                "number" to LONGEST_NUMBER,
                "printed" to LONGEST_PRINTED,
                "rarity" to LONGEST_RARITY,
                "illustrator" to LONGEST_NAME,
                "category" to LONGEST_RARITY,
            )
    }
}
