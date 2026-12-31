package dk.frankbille.kortopia.server.backoffice.card

/** A field that can be corrected, as the form on the card page shows it. */
data class CorrectableField(
    val key: String,
    val title: String,
    /** What the card has now, corrected or as delivered. Empty means that the field is empty. */
    val value: String,
    /** What the source says now. Null when it says nothing. */
    val delivered: String?,
    val longest: Int,
)
