package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.portfolio.change.PortfolioChangeService
import dk.frankbille.kortopia.server.portfolio.copy.ChangedCopy
import dk.frankbille.kortopia.server.portfolio.copy.CopyState
import dk.frankbille.kortopia.server.portfolio.copy.NewCopy
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyBatchRepository
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyRepository
import dk.frankbille.kortopia.server.portfolio.copy.checkUuid
import dk.frankbille.kortopia.server.portfolio.copy.findUuid
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueMarkService
import dk.frankbille.kortopia.server.portfolio.value.dayOf
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Takes the changes in, in order: first in memory, then each row is written once. */
@Service
class PortfolioChangeIntakeService(
    private val portfolioChangeService: PortfolioChangeService,
    private val portfolioCopyRepository: PortfolioCopyRepository,
    private val portfolioCopyBatchRepository: PortfolioCopyBatchRepository,
    private val portfolioValueMarkService: PortfolioValueMarkService,
    private val clock: Clock,
) {

    /** In the transaction that has locked the user. */
    @Transactional(propagation = MANDATORY)
    fun takeIn(
        userId: String,
        inputs: List<PortfolioChangeInput>,
        change: Change,
    ): TakenChanges {
        val changeIds = inputs.mapNotNull { findUuid(it.id) }
        val receivedIds =
            portfolioChangeService
                .findReceivedIds(userId, changeIds)
                .toHashSet()
        val storedStates = findStates(userId, inputs.mapNotNull { findUuid(it.copy) })
        val now = clock.millis()
        val copies =
            CopiesInRequest(
                storedStates = storedStates,
                storedCount =
                    if (inputs.any { it.type == "add" }) {
                        portfolioCopyRepository.countWithRemoved(
                            userId,
                        )
                    } else {
                        0
                    },
                receivedAt = now,
                storedChangeTimes = findChangeTimes(userId, inputs),
            )

        val acceptedIds = mutableListOf<String>()
        val refused = mutableListOf<RefusedChange>()
        for (input in inputs) {
            try {
                val id = checkUuid(input.id, "id")
                if (!receivedIds.add(id)) {
                    continue
                }
                copies.apply(input)
                acceptedIds += id
            } catch (exception: ErrorCodeException) {
                refused += RefusedChange(input.id ?: "", exception.errorCode.code, exception.detail)
            }
        }

        save(userId, copies, storedStates, change)
        portfolioChangeService.saveReceived(userId, acceptedIds, now)
        return TakenChanges(refused, copies.findSentButStillRemoved())
    }

    private fun save(
        userId: String,
        copies: CopiesInRequest,
        storedStates: Map<String, CopyState>,
        change: Change,
    ) {
        val added =
            copies.addedCopies.values.map {
                NewCopy(it.id, it.card, copies.states.getValue(it.id), it.addedAt)
            }
        portfolioCopyBatchRepository.insertCopies(userId, added, change)
        val changed =
            storedStates.keys
                .filter { copies.states[it] != storedStates[it] }
                .map { ChangedCopy(it, copies.states.getValue(it)) }
        portfolioCopyBatchRepository.updateCopies(userId, changed, change)
        portfolioCopyBatchRepository.insertPast(
            userId,
            // Two changes at the same moment: what the copy was before the first of them is what counts.
            copies.past.distinctBy { PastMoment(it.copyId, it.untilAt) },
        )
        copies.changedFrom?.let { portfolioValueMarkService.markPortfolio(userId, dayOf(it).toInt()) }
    }

    private fun findStates(
        userId: String,
        copyIds: List<String>,
    ): Map<String, CopyState> =
        if (copyIds.isEmpty()) {
            emptyMap()
        } else {
            portfolioCopyRepository
                .findStates(userId, copyIds.toTypedArray())
                .associate { it.id to CopyState(it.version, it.condition, it.removedAt) }
        }

    /** For the copies that are changed in this request. */
    private fun findChangeTimes(
        userId: String,
        inputs: List<PortfolioChangeInput>,
    ): Map<String, Long> {
        val copyIds =
            inputs
                .filter { it.type == "change" }
                .mapNotNull { findUuid(it.copy) }
        if (copyIds.isEmpty()) {
            return emptyMap()
        }
        return portfolioCopyRepository
            .findChangeTimes(userId, copyIds.toTypedArray())
            .associate { it.id to it.changedAt }
    }

    private data class PastMoment(
        val copyId: String,
        val untilAt: Long,
    )
}
