package dk.frankbille.kortopia.server.portfolio.move

import dk.frankbille.kortopia.server.administration.AdministrationService
import dk.frankbille.kortopia.server.administration.AdministratorActionType.PORTFOLIO_MOVED
import dk.frankbille.kortopia.server.exceptions.ErrorCode.INVALID
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.portfolio.copy.MOST_COPIES
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyBatchRepository
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyRepository
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioWriteService
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueMarkService
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueService
import dk.frankbille.kortopia.server.session.ActingAdministrator
import dk.frankbille.kortopia.server.user.UserService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionOperations

/** All days there are. */
private const val FROM_THE_FIRST_DAY = 0

/**
 * Moves a whole portfolio to a user who has none. The copies keep their ids, and the first user keeps a row for each that
 * says so: see "Moving a portfolio" in docs/DECISIONS.md.
 */
@Service
class PortfolioMoveService(
    private val administrationService: AdministrationService,
    private val userService: UserService,
    private val portfolioWriteService: PortfolioWriteService,
    private val portfolioCopyRepository: PortfolioCopyRepository,
    private val portfolioCopyBatchRepository: PortfolioCopyBatchRepository,
    private val portfolioMoveRepository: PortfolioMoveRepository,
    private val portfolioValueMarkService: PortfolioValueMarkService,
    private val portfolioValueService: PortfolioValueService,
    private val transaction: TransactionOperations,
) {

    /** Why the portfolio can't be moved to that user. Null if it can. */
    fun findReasonNotToMove(
        fromUserId: String,
        toUserId: String,
    ): String? =
        when {
            fromUserId == toUserId -> {
                "It is the same user"
            }

            countCopies(fromUserId) == 0L -> {
                "There are no cards to move"
            }

            countCopies(toUserId) > 0 -> {
                "The user who is to have the cards has some already, and two portfolios are never put together"
            }

            portfolioMoveRepository.countAfterwards(fromUserId, toUserId) > MOST_COPIES -> {
                "With those that the two have removed, it is more cards than a portfolio can have"
            }

            else -> {
                null
            }
        }

    /** All of it or nothing. The apps of both follow at their next sync. */
    fun movePortfolio(
        administrator: ActingAdministrator,
        fromUserId: String,
        toUserId: String,
    ) {
        transaction.executeWithoutResult {
            // From here on no user can be deleted, and no other portfolio moved.
            administrationService.requireAdministrator(administrator)
            val from = userService.getUser(fromUserId).username
            val to = userService.getUser(toUserId).username
            val copies =
                portfolioWriteService.writeBoth(fromUserId, toUserId) { change, otherChange ->
                    move(fromUserId, toUserId, change, otherChange)
                }
            val cards = if (copies == 1L) "1 card" else "$copies cards"
            administrationService.recordAction(administrator, PORTFOLIO_MOVED, "$from to $to, $cards")
        }
        portfolioValueService.wake()
    }

    private fun move(
        fromUserId: String,
        toUserId: String,
        fromChange: Change,
        toChange: Change,
    ): Long {
        findReasonNotToMove(fromUserId, toUserId)?.let { throw PortfolioNotMovedException(it) }
        val copies = countCopies(fromUserId)
        portfolioMoveRepository.matchWithoutComparingAll()
        portfolioMoveRepository.forgetWhenRemoved(toUserId)
        portfolioMoveRepository.deletePastOfSameCopies(fromUserId, toUserId)
        portfolioCopyBatchRepository.copyToUser(fromUserId, toUserId, toChange)
        portfolioMoveRepository.copyPast(fromUserId, toUserId)
        portfolioMoveRepository.deletePast(fromUserId)
        portfolioMoveRepository.markMovedAway(fromUserId, fromChange.revision)
        for (userId in listOf(fromUserId, toUserId).sorted()) {
            portfolioValueMarkService.markPortfolio(userId, FROM_THE_FIRST_DAY)
        }
        return copies
    }

    private fun countCopies(userId: String): Long = portfolioCopyRepository.countByUserIdAndRemovedAtIsNull(userId)
}

class PortfolioNotMovedException(
    reason: String,
) : ErrorCodeException("Nothing was moved. $reason", INVALID, HttpStatus.CONFLICT)
