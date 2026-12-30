package dk.frankbille.kortopia.server.portfolio.value

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional

/** How many cards are named in one statement. */
private const val CARDS_AT_A_TIME = 5000

/**
 * Whoever changes a portfolio or a price marks the days it touches in the same transaction, and calls
 * [PortfolioValueService.wake] afterwards. The days are then worked out there, one user at a time and without holding a
 * lock meanwhile, so nobody has to wait for it.
 */
@Service
class PortfolioValueMarkService(
    private val portfolioValueWorkRepository: PortfolioValueWorkRepository,
) {

    /**
     * The user's portfolio is another one from [day] on. Who marks several users does it in the order of their ids, and as
     * the last thing in the transaction: whoever marks them all has to wait for it.
     */
    @Transactional(propagation = MANDATORY)
    fun markPortfolio(
        userId: String,
        day: Int,
    ) = portfolioValueWorkRepository.mark(userId, day)

    /** There is a new day with prices, and the ones from [day] on have to be worked out for everybody. */
    @Transactional(propagation = MANDATORY)
    fun markNewDay(day: Int) {
        portfolioValueWorkRepository.lockAllInOrder()
        portfolioValueWorkRepository.markAll(day)
    }

    /** These cards have another price from [day] on. */
    @Transactional(propagation = MANDATORY)
    fun markCards(
        cardIds: Collection<String>,
        day: Int,
    ) {
        portfolioValueWorkRepository.lockAllInOrder()
        cardIds
            .chunked(CARDS_AT_A_TIME)
            .forEach { portfolioValueWorkRepository.markOwners(it.toTypedArray(), day) }
    }
}
