package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.portfolio.grading.GradingCompany

data class GradingCompanyResponse(
    val code: String,
    val name: String,
    val numberPattern: String,
    val numberExample: String,
    val page: String?,
    val grades: List<GradeResponse>,
) {

    constructor(company: GradingCompany) : this(
        code = company.code,
        name = company.title,
        numberPattern = company.numberPattern,
        numberExample = company.numberExample,
        page = company.page,
        grades = company.grades.map(::GradeResponse),
    )
}
