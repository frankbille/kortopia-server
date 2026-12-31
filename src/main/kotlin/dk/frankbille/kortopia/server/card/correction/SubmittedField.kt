package dk.frankbille.kortopia.server.card.correction

/** What a field has in the form: what was submitted, and what the page showed when it was opened. */
data class SubmittedField(
    val submitted: String,
    val original: String,
)
