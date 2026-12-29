package dk.frankbille.kortopia.server.feed

import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionOperations

@Service
class FeedService(
    private val feedRepository: FeedRepository,
    private val transaction: TransactionOperations,
) {

    /**
     * One writer at a time for each feed, until its transaction is over. Otherwise a phone could be told of a change
     * while one with a lower number isn't there yet, and never hear of that.
     */
    fun <T : Any> write(
        feedName: FeedName,
        work: (Change) -> T,
    ): T =
        transaction.execute {
            feedRepository.lock(feedName.id)
            val change = Change(feedRepository.findRevision(feedName.id) + 1)
            val result = work(change)
            if (change.isUsed) {
                feedRepository.updateRevision(feedName.id, change.revision)
            }
            result
        }

    /** The last change that can be read. Ask for this first, and then for nothing newer. */
    fun findLastRevision(feedName: FeedName): Long = feedRepository.findRevision(feedName.id)
}
