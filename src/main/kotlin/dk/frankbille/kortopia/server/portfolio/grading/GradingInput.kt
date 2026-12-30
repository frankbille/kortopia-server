package dk.frankbille.kortopia.server.portfolio.grading

/** Every field may be missing here: see [checkGrading]. */
data class GradingInput(
    val company: String?,
    val grade: String?,
    val number: String?,
) {

    /** As in [Grading]. */
    override fun toString(): String = "GradingInput(company=$company, grade=$grade)"
}
