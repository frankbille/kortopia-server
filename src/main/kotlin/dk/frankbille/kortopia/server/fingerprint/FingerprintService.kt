package dk.frankbille.kortopia.server.fingerprint

import dk.frankbille.kortopia.server.card.ChangesQuestion
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.feed.UnknownCursorException
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service

private const val NO_CHARACTER = '\u0000'

@Service
class FingerprintService(
    private val cardFingerprintRepository: CardFingerprintRepository,
    private val feedService: FeedService,
    private val cursorService: CursorService,
) {

    /**
     * The key of a position is the id of the card. Whether the card itself is removed doesn't matter here: the app only
     * compares with cards it has, and hears of those in the feed of the cards.
     */
    fun findChanges(
        method: FingerprintMethod,
        question: ChangesQuestion,
    ): FingerprintChanges {
        val lastRevision = feedService.findLastRevision(FeedName.FINGERPRINTS)
        val position = cursorService.read(question.scope, question.cursor, lastRevision)
        if (NO_CHARACTER in position.key) {
            throw UnknownCursorException()
        }
        val rows =
            cardFingerprintRepository.findChanges(
                method = method.id,
                revision = position.revision,
                afterId = position.key,
                lastRevision = lastRevision,
                // A phone that begins has nothing to remove.
                isWithRemoved = !question.cursor.isNullOrEmpty(),
                isAnyLanguage = question.languages.isEmpty(),
                languages = question.languages,
                // One more than asked for, to know whether there is more.
                limit = Limit.of(question.limit + 1),
            )
        val page = rows.take(question.limit)
        val hasMore = rows.size > page.size
        val nextPosition =
            if (hasMore) {
                page.last().let { Position(it.revision, it.cardId) }
            } else {
                Position.after(lastRevision)
            }
        return FingerprintChanges(method, cursorService.write(question.scope, nextPosition), hasMore, page)
    }
}
