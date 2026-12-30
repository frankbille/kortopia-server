package dk.frankbille.kortopia.server.portfolio.copy

import dk.frankbille.kortopia.server.exceptions.NotSignedInException
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.user.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionOperations

@Service
class PortfolioWriteService(
    private val userRepository: UserRepository,
    private val transaction: TransactionOperations,
) {

    /**
     * One writer at a time for each user, and changes become visible in the order of their numbers, as with `feed`. The
     * user's row is locked before [work] reads anything, so nothing may be loaded before this is called.
     */
    fun <T : Any> write(
        userId: String,
        work: (change: Change, lastRevision: Long) -> T,
    ): T =
        transaction.execute {
            userRepository.lock(userId)
            val lastRevision = findLastRevision(userId)
            val change = Change(lastRevision + 1)
            val result = work(change, lastRevision)
            if (change.isUsed) {
                userRepository.updatePortfolioRevision(userId, change.revision)
            }
            result
        }

    /**
     * The same for the portfolios of two users in one transaction. The users are locked in the order of their ids, so that
     * two of these can't wait for each other.
     */
    fun <T : Any> writeBoth(
        userId: String,
        otherUserId: String,
        work: (change: Change, otherChange: Change) -> T,
    ): T =
        if (userId < otherUserId) {
            write(userId) { change, _ -> write(otherUserId) { otherChange, _ -> work(change, otherChange) } }
        } else {
            write(otherUserId) { otherChange, _ -> write(userId) { change, _ -> work(change, otherChange) } }
        }

    /** The last change that can be read. Ask for this first, and then for nothing newer. Takes no lock. */
    fun findLastRevision(userId: String): Long =
        userRepository.findPortfolioRevision(userId)
            // The user was deleted while the request was on its way.
            ?: throw NotSignedInException()
}
