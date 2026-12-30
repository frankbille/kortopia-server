package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.portfolio.grading.Grading

data class GradingResponse(
    val company: String,
    val grade: String,
    val number: String?,
) {

    constructor(grading: Grading) : this(grading.company, grading.grade, grading.number)

    /** As in [Grading]. */
    override fun toString(): String = "GradingResponse(company=$company, grade=$grade)"
}
