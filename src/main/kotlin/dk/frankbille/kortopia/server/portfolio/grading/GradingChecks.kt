package dk.frankbille.kortopia.server.portfolio.grading

import dk.frankbille.kortopia.server.exceptions.InvalidInputException

/** Null when the copy isn't graded any more, which is sent as an empty company. No message has the number in it. */
fun checkGrading(input: GradingInput): Grading? {
    val code = input.company ?: throw InvalidInputException("grading.company is missing")
    if (code.isEmpty()) {
        if (input.grade != null || input.number != null) {
            throw InvalidInputException("grading has nothing else when the company is empty")
        }
        return null
    }
    val company =
        GradingCompany.find(code)
            ?: throw InvalidInputException(
                "grading.company must be empty or one of ${GradingCompany.entries.joinToString { it.code }}",
            )
    val grade = input.grade ?: throw InvalidInputException("grading.grade is missing")
    if (!company.hasGrade(grade)) {
        throw InvalidInputException("grading.grade isn't one that ${company.title} gives")
    }
    if (input.number != null && !company.canHaveNumber(input.number)) {
        throw InvalidInputException("grading.number can't be right for ${company.title}")
    }
    return Grading(company.code, grade, input.number)
}
