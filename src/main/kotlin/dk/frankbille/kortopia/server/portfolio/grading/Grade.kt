package dk.frankbille.kortopia.server.portfolio.grading

/**
 * One of the grades that a company gives.
 *
 * @property code is in the API, in the database and on phones, so it can't be changed
 * @property name what comes after the name of the company, as in "PSA 9". No other grade of the company has the same
 * @property title the company's own words for the grade. Null when they are in the name, or when we haven't seen them
 */
class Grade(
    val code: String,
    val name: String,
    val title: String? = null,
)
