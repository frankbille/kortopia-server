package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.user.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionOperations

/** Works out the days of one user at a time, and saves those that became another. */
@Service
class PortfolioValueCalculationService(
    private val portfolioHistoryService: PortfolioHistoryService,
    private val portfolioValueWorkRepository: PortfolioValueWorkRepository,
    private val portfolioValueRepository: PortfolioValueRepository,
    private val portfolioValueBatchRepository: PortfolioValueBatchRepository,
    private val portfolioGradedValueRepository: PortfolioGradedValueRepository,
    private val gradedPartJsonService: GradedPartJsonService,
    private val userRepository: UserRepository,
    private val transaction: TransactionOperations,
) {

    /** Holds nobody up while it works them out. */
    fun calculate(userId: String) {
        val marks = portfolioValueWorkRepository.findMarks(userId) ?: return
        val history = portfolioHistoryService.calculateDays(userId, marks.fromDay)
        transaction.executeWithoutResult { save(userId, marks, history) }
    }

    private fun save(
        userId: String,
        marks: PortfolioValueMarks,
        history: PortfolioHistory,
    ) {
        // The user's row first, as when a portfolio is written or a user deleted, so that two can't wait for each other.
        if (userRepository.lock(userId) == 0) {
            return
        }
        portfolioValueWorkRepository.lock(userId)
        val now = portfolioValueWorkRepository.findState(userId)
        // Something changed while the days were worked out, and they may have some of it. The user is still marked, so
        // they are done again.
        if (now.marks != marks.marks) {
            return
        }
        // Each view has a number of its own, so that who asks for one hears nothing of what only changed in the other.
        val isWritten = saveChangedDays(userId, history.days, now.revision + 1)
        val isGradedWritten = saveChangedGradedDays(userId, history.gradedDays, now.gradedRevision + 1)
        portfolioValueWorkRepository.finish(
            userId = userId,
            revision = if (isWritten) now.revision + 1 else now.revision,
            gradedRevision = if (isGradedWritten) now.gradedRevision + 1 else now.gradedRevision,
        )
    }

    /** Only the days that are another than before, so that the phones hear of nothing else. */
    private fun saveChangedDays(
        userId: String,
        days: List<ValueDay>,
        revision: Long,
    ): Boolean {
        if (days.isEmpty()) {
            return false
        }
        val before =
            portfolioValueRepository
                .findFrom(userId, days.minOf { it.day })
                .toHashSet()
        val changed = days.filterNot { it in before }
        portfolioValueBatchRepository.saveDays(userId, changed, revision)
        return changed.isNotEmpty()
    }

    private fun saveChangedGradedDays(
        userId: String,
        days: List<GradedValueDay>,
        revision: Long,
    ): Boolean {
        if (days.isEmpty()) {
            return false
        }
        val before =
            portfolioGradedValueRepository
                .findFrom(userId, days.minOf { it.day.day })
                .mapTo(HashSet()) {
                    GradedValueDay(it.toValueDay(), gradedPartJsonService.read(checkNotNull(it.graded)))
                }
        val changed =
            days
                .filterNot { it in before }
                .map { GradedDayRow(it.day, gradedPartJsonService.write(it.graded)) }
        portfolioValueBatchRepository.saveGradedDays(userId, changed, revision)
        return changed.isNotEmpty()
    }
}
