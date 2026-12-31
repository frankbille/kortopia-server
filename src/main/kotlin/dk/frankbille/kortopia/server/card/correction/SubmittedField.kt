package dk.frankbille.kortopia.server.card.correction

/**
 * What a field has in the form: what was submitted, what the page showed when it was opened, and what the page showed
 * the source said for it (empty when it said nothing). The last is the starting point a correction is kept with, so
 * that a change the administrator has not seen still gives a notice.
 */
data class SubmittedField(
    val submitted: String,
    val original: String,
    val source: String,
)
