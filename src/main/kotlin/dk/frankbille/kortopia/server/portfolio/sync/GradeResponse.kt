package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.portfolio.grading.Grade

data class GradeResponse(
    val code: String,
    val name: String,
    val title: String?,
) {

    constructor(grade: Grade) : this(grade.code, grade.name, grade.title)
}
