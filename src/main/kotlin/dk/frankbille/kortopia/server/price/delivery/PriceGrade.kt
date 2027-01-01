package dk.frankbille.kortopia.server.price.delivery

/** The codes of a grading company and one of its grades. */
data class PriceGrade(
    val company: String,
    val grade: String,
)
