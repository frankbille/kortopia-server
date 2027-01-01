package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.portfolio.grading.GradingCompany

/** A company and a grade as on the label, such as "PSA 9". Codes that this version doesn't know are shown as they are. */
object GradeLabel {

    fun write(
        company: String,
        grade: String,
    ): String {
        val known = GradingCompany.find(company)
        val name = known?.grades?.firstOrNull { it.code == grade }?.name
        return if (known == null || name == null) "$company $grade" else "${known.title} $name"
    }
}
