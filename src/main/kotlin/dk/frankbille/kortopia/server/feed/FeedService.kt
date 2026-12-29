package dk.frankbille.kortopia.server.feed

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class FeedService(
    private val feedRepository: FeedRepository,
) {

    /**
     * One writer at a time for each feed, until its transaction is over. Otherwise a phone could be told of a change
     * while one with a lower number isn't there yet, and never hear of that.
     */
    @Transactional
    fun <T> write(
        feedName: FeedName,
        work: (Change) -> T,
    ): T {
        feedRepository.lock(feedName.id)
        val change = Change(feedRepository.findRevision(feedName.id) + 1)
        val result = work(change)
        if (change.isUsed) {
            feedRepository.updateRevision(feedName.id, change.revision)
        }
        return result
    }

    /** The last change that can be read. Ask for this first, and then for nothing newer. */
    fun findLastRevision(feedName: FeedName): Long = feedRepository.findRevision(feedName.id)
}
