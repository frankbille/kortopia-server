package dk.frankbille.kortopia.server.portfolio.change

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

/** A change that is sent again after this long can still not double a card: the copy's own id is known. */
private val KEPT_FOR = Duration.ofDays(400)

/** The ids of the changes that were taken in. */
@Service
class PortfolioChangeService(
    private val portfolioChangeRepository: PortfolioChangeRepository,
    private val clock: Clock,
) {

    fun findReceivedIds(
        userId: String,
        ids: List<String>,
    ): List<String> =
        if (ids.isEmpty()) {
            emptyList()
        } else {
            portfolioChangeRepository.findReceivedIds(userId, ids.toTypedArray())
        }

    @Transactional(propagation = MANDATORY)
    fun saveReceived(
        userId: String,
        ids: List<String>,
        receivedAt: Long,
    ) {
        portfolioChangeRepository.saveAll(
            ids.map { PortfolioChange(PortfolioChangeId(userId, it), receivedAt) },
        )
    }

    @Transactional
    fun deleteOldChanges() = portfolioChangeRepository.deleteReceivedBefore(clock.millis() - KEPT_FOR.toMillis())
}
