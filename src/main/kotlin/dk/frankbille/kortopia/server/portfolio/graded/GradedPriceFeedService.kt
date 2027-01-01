package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.feed.CursorExpiredException
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.feed.UnknownCursorException
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioWriteService
import dk.frankbille.kortopia.server.price.graded.GradedPriceSeries
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service

private const val PRICES_IN_AN_ANSWER = 5000
private const val MOST_PRICES_IN_AN_ANSWER = 10_000

/** A key has the portfolio's number, and in the middle of pages three more. */
private const val PARTS_OF_A_KEY = 1
private const val PARTS_OF_A_PAGING_KEY = 4

/**
 * The prices for a company and a grade that are new to a user's phone: those that changed, and all of a card that has a
 * copy that changed, as the phone may have nothing about such a card.
 */
@Service
class GradedPriceFeedService(
    private val heldGradedPriceRepository: HeldGradedPriceRepository,
    private val feedService: FeedService,
    private val portfolioWriteService: PortfolioWriteService,
    private val cursorService: CursorService,
) {

    fun findChanges(
        userId: String,
        cursor: String?,
        limit: Int?,
    ): GradedPriceChanges {
        val most = limit ?: PRICES_IN_AN_ANSWER
        if (most !in 1..MOST_PRICES_IN_AN_ANSWER) {
            throw InvalidInputException("limit must be from 1 to $MOST_PRICES_IN_AN_ANSWER")
        }
        // Both numbers first: what changes from here on comes again next time.
        val lastPriceRevision = feedService.findLastRevision(FeedName.GRADED_PRICES)
        val lastPortfolioRevision = portfolioWriteService.findLastRevision(userId)
        val scope = "graded prices $userId"
        val from = read(scope, cursor, lastPriceRevision, lastPortfolioRevision)
        val paging = from.paging
        // Those of the first page.
        val priceRevision = paging?.priceRevision ?: lastPriceRevision
        val portfolioRevision = paging?.portfolioRevision ?: lastPortfolioRevision

        val isAnythingNewer =
            lastPriceRevision > from.priceRevision || lastPortfolioRevision > from.portfolioRevision
        val rows =
            if (isAnythingNewer) {
                heldGradedPriceRepository.findChanges(
                    userId = userId,
                    priceRevision = from.priceRevision,
                    portfolioRevision = from.portfolioRevision,
                    afterId = paging?.afterId ?: 0,
                    // One more, to know whether there is more.
                    limit = Limit.of(most + 1),
                )
            } else {
                emptyList<GradedPriceSeries>()
            }
        val page = rows.take(most)
        val isMore = rows.size > page.size
        val next =
            if (isMore) {
                from.copy(paging = GradedPricePaging(page.last().id, priceRevision, portfolioRevision))
            } else {
                GradedPriceCursor(priceRevision, portfolioRevision, paging = null)
            }
        return GradedPriceChanges(cursorService.write(scope, positionOf(next)), isMore, page)
    }

    private fun positionOf(cursor: GradedPriceCursor): Position {
        val paging = cursor.paging
        val key =
            if (paging == null) {
                "${cursor.portfolioRevision}"
            } else {
                with(paging) { "${cursor.portfolioRevision}.$afterId.$priceRevision.$portfolioRevision" }
            }
        return Position(cursor.priceRevision, key)
    }

    private fun read(
        scope: String,
        cursor: String?,
        lastPriceRevision: Long,
        lastPortfolioRevision: Long,
    ): GradedPriceCursor {
        if (cursor.isNullOrEmpty()) {
            return GradedPriceCursor(0, 0, paging = null)
        }
        val position = cursorService.read(scope, cursor, lastPriceRevision)
        val numbers = position.key.split('.').map { it.toLongOrNull()?.takeIf { number -> number >= 0 } }
        if (numbers.size != PARTS_OF_A_KEY && numbers.size != PARTS_OF_A_PAGING_KEY) {
            throw UnknownCursorException()
        }
        val parts = numbers.map { it ?: throw UnknownCursorException() }
        val paging =
            if (parts.size == PARTS_OF_A_PAGING_KEY) {
                val (_, afterId, priceRevision, portfolioRevision) = parts
                if (afterId > Int.MAX_VALUE) {
                    throw UnknownCursorException()
                }
                GradedPricePaging(afterId.toInt(), priceRevision, portfolioRevision)
            } else {
                null
            }
        val read = GradedPriceCursor(position.revision, parts.first(), paging)
        val highestPriceRevision = maxOf(read.priceRevision, paging?.priceRevision ?: 0)
        val highestPortfolioRevision = maxOf(read.portfolioRevision, paging?.portfolioRevision ?: 0)
        // From a time that has been undone.
        if (highestPriceRevision > lastPriceRevision || highestPortfolioRevision > lastPortfolioRevision) {
            throw CursorExpiredException()
        }
        return read
    }
}
