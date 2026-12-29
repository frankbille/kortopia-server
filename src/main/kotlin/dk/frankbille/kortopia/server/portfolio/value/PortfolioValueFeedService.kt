package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.feed.UnknownCursorException
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service

private const val DAYS_IN_AN_ANSWER = 5000
private const val MOST_DAYS_IN_AN_ANSWER = 10_000
private const val PARTS_OF_A_KEY = 3

/** The days that have changed since a cursor. */
@Service
class PortfolioValueFeedService(
    private val portfolioValueRepository: PortfolioValueRepository,
    private val portfolioValueWorkRepository: PortfolioValueWorkRepository,
    private val cursorService: CursorService,
) {

    fun findChanges(
        userId: String,
        cursor: String?,
        limit: Int?,
    ): PortfolioValueChanges {
        val most = limit ?: DAYS_IN_AN_ANSWER
        if (most !in 1..MOST_DAYS_IN_AN_ANSWER) {
            throw InvalidInputException("limit must be from 1 to $MOST_DAYS_IN_AN_ANSWER")
        }
        val scope = "values $userId"
        val lastRevision = portfolioValueWorkRepository.findRevision(userId) ?: 0
        val from = cursorService.read(scope, cursor, lastRevision)
        val after = readKey(from.key)
        val rows =
            portfolioValueRepository.findChanges(
                userId = userId,
                lastRevision = lastRevision,
                revision = from.revision,
                day = after.day,
                source = after.source,
                currency = after.currency,
                // One more, to know whether there is more.
                limit = Limit.of(most + 1),
            )
        val page = rows.take(most)
        val isMore = rows.size > page.size
        val next =
            if (isMore) {
                positionOf(page.last())
            } else {
                Position.after(lastRevision)
            }
        return PortfolioValueChanges(
            cursor = cursorService.write(scope, next),
            isMore = isMore,
            days = page.map { it.toValueDay() },
        )
    }

    private fun positionOf(day: ChangedValueDay) = Position(day.revision, "${day.day}.${day.source}.${day.currency}")

    private fun readKey(text: String): ValueKey {
        if (text.isEmpty()) {
            return ValueKey(Int.MIN_VALUE, "", "")
        }
        val parts = text.split('.')
        val day = parts[0].toIntOrNull()
        if (parts.size != PARTS_OF_A_KEY || day == null || '\u0000' in text) {
            throw UnknownCursorException()
        }
        return ValueKey(day, parts[1], parts[2])
    }

    /** How far somebody has read within one change. */
    private class ValueKey(
        val day: Int,
        val source: String,
        val currency: String,
    )
}
