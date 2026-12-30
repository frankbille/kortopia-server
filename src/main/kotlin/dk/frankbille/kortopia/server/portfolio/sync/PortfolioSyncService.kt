package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyRepository
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioWriteService
import dk.frankbille.kortopia.server.portfolio.copy.SavedCard
import dk.frankbille.kortopia.server.portfolio.copy.StoredCopy
import dk.frankbille.kortopia.server.portfolio.copy.checkUuid
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueService
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper

private const val MOST_CHANGES_AT_ONCE = 5000
private const val MOST_IN_AN_ANSWER = 2000

/** Takes in what a phone has changed, and tells it what has changed since its cursor. */
@Service
class PortfolioSyncService(
    private val portfolioWriteService: PortfolioWriteService,
    private val portfolioChangeIntakeService: PortfolioChangeIntakeService,
    private val portfolioCopyRepository: PortfolioCopyRepository,
    private val portfolioValueService: PortfolioValueService,
    private val cursorService: CursorService,
    private val json: ObjectMapper,
) {

    fun sync(
        userId: String,
        input: PortfolioSyncInput,
    ): PortfolioChanges {
        val limit = input.limit ?: MOST_IN_AN_ANSWER
        if (limit !in 1..MOST_IN_AN_ANSWER) {
            throw InvalidInputException("limit must be from 1 to $MOST_IN_AN_ANSWER")
        }
        if (input.changes.size > MOST_CHANGES_AT_ONCE) {
            throw InvalidInputException("At most $MOST_CHANGES_AT_ONCE changes in one request")
        }
        val changes = input.changes.map { it ?: throw InvalidInputException("A change can't be null") }

        val scope = "portfolio $userId"
        val start =
            if (changes.isEmpty()) {
                // Only reading needs no turn to write.
                val lastRevision = portfolioWriteService.findLastRevision(userId)
                SyncStart(readPosition(scope, input.cursor, lastRevision), lastRevision, TakenChanges.NONE)
            } else {
                takeIn(userId, changes, scope, input.cursor)
            }
        return readPage(userId, scope, start, isFromTheStart = input.cursor.isNullOrEmpty(), limit = limit)
    }

    private fun takeIn(
        userId: String,
        changes: List<PortfolioChangeInput>,
        scope: String,
        cursor: String?,
    ): SyncStart {
        val start =
            portfolioWriteService.write(userId) { change, lastRevision ->
                // Before anything is written: nothing may be saved for a cursor that is refused.
                val position = readPosition(scope, cursor, lastRevision)
                val taken = portfolioChangeIntakeService.takeIn(userId, changes, change)
                SyncStart(position, if (change.isUsed) change.revision else lastRevision, taken)
            }
        portfolioValueService.wake()
        return start
    }

    private fun readPosition(
        scope: String,
        cursor: String?,
        lastRevision: Long,
    ): Position {
        val position = cursorService.read(scope, cursor, lastRevision)
        if (position.key.isNotEmpty()) {
            checkUuid(position.key, "The cursor's position")
        }
        return position
    }

    private fun readPage(
        userId: String,
        scope: String,
        start: SyncStart,
        isFromTheStart: Boolean,
        limit: Int,
    ): PortfolioChanges {
        val rows =
            portfolioCopyRepository.findChanges(
                userId = userId,
                revision = start.position.revision,
                afterId = start.position.key,
                lastRevision = start.lastRevision,
                isFromTheStart = isFromTheStart,
                // One more, to know whether there is more.
                limit = Limit.of(limit + 1),
            )
        val isMore = rows.size > limit
        val page = rows.take(limit)
        val next =
            if (isMore) {
                Position(page.last().revision, page.last().id)
            } else {
                Position.after(start.lastRevision)
            }
        val removedIds =
            page
                .filter { it.removedAt != null }
                .map { it.id }
                .plus(start.taken.stillRemovedIds)
                .distinct()
        return PortfolioChanges(
            cursor = cursorService.write(scope, next),
            isMore = isMore,
            refused = start.taken.refused,
            copies = page.filter { it.removedAt == null }.map(::readCopy),
            removedIds = removedIds,
        )
    }

    private fun readCopy(copy: StoredCopy) =
        SyncedCopy(
            id = copy.id,
            card = json.readValue(copy.card, SavedCard::class.java),
            version = copy.version,
            condition = copy.condition,
            grading = copy.grading,
            addedAt = copy.addedAt,
        )

    /** Where the answer begins and ends, and what there is to tell of the changes. */
    private class SyncStart(
        val position: Position,
        val lastRevision: Long,
        val taken: TakenChanges,
    )
}
