package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.portfolio.grading.GradingCompany
import org.springframework.stereotype.Service

@Service
class GradedCardService(
    private val gradedCardRepository: GradedCardRepository,
) {

    /** Those that a price can be delivered for. A portfolio keeps codes that this version doesn't know. */
    fun findCards(): List<GradedCard> =
        gradedCardRepository
            .findHeld()
            .filter { GradingCompany.find(it.company)?.hasGrade(it.grade) == true }
}
