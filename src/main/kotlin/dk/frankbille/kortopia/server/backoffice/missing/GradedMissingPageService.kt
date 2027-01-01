package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.CardRowService
import dk.frankbille.kortopia.server.backoffice.GradeLabel
import dk.frankbille.kortopia.server.portfolio.graded.GradedCard
import dk.frankbille.kortopia.server.portfolio.graded.GradedCardService
import org.springframework.stereotype.Service

private const val CARDS_READ_AT_ONCE = 2000

/** What the list of graded cards without a price shows. It only reads, without a transaction. */
@Service
class GradedMissingPageService(
    private val gradedCardService: GradedCardService,
    private val cardRowService: CardRowService,
) {

    /** Only which card and grade, so all of them can be in memory. */
    fun findCards(): List<GradedCard> = gradedCardService.findCardsWithoutPrice()

    /** In the order of [cards]. */
    fun findRows(cards: List<GradedCard>): List<GradedMissingRow> {
        val rows = cardRowService.findRows(cards.map { it.card }.distinct()).associateBy { it.id }
        return cards.mapNotNull { held ->
            rows[held.card]?.let {
                GradedMissingRow(it, held.version, GradeLabel.write(held.company, held.grade))
            }
        }
    }

    /** The same for a long list, some at a time, so that the cards themselves are never all in memory. */
    fun forEachRow(
        cards: List<GradedCard>,
        work: (GradedMissingRow) -> Unit,
    ) {
        cards.chunked(CARDS_READ_AT_ONCE).forEach { findRows(it).forEach(work) }
    }
}
