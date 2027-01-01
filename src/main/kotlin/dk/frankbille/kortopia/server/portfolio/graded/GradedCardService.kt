package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.portfolio.grading.GradingCompany
import org.springframework.stereotype.Service

@Service
class GradedCardService(
    private val gradedCardRepository: GradedCardRepository,
) {

    /** Those that a price can be delivered for. A portfolio keeps codes that this version doesn't know. */
    fun findCards(): List<GradedCard> = gradedCardRepository.findHeld().filter(::isKnown)

    /** Those of [findCards] that no source has a price for, by card, version, company and grade. */
    fun findCardsWithoutPrice(): List<GradedCard> = gradedCardRepository.findHeldWithoutPrice().filter(::isKnown)

    private fun isKnown(card: GradedCard) = GradingCompany.find(card.company)?.hasGrade(card.grade) == true
}
