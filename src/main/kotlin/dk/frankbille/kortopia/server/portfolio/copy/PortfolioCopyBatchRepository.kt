package dk.frankbille.kortopia.server.portfolio.copy

import dk.frankbille.kortopia.server.feed.Change
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.sql.Types

/** In parts: an import can be small and still become very many rows. */
private const val COPIES_AT_A_TIME = 1000

/**
 * Writes many copies at once, which JPA is slow at: an import can have 50,000. **Every statement is limited to one user's
 * copies**, but for [copyToUser]. A [Change] is only asked for its number when there is a row to write.
 */
@Repository
class PortfolioCopyBatchRepository(
    private val jdbcTemplate: NamedParameterJdbcTemplate,
    private val json: ObjectMapper,
) {

    fun insertCopies(
        userId: String,
        copies: List<NewCopy>,
        change: Change,
    ) = copies
        .chunked(COPIES_AT_A_TIME)
        .forEach { insertPart(userId, it, change) }

    fun updateCopies(
        userId: String,
        copies: List<ChangedCopy>,
        change: Change,
    ) {
        val rows =
            copies.map { copy ->
                MapSqlParameterSource()
                    .addValue("userId", userId)
                    .addValue("id", copy.id)
                    .addState(copy.state)
                    .addValue("revision", change.revision)
            }
        jdbcTemplate.batchUpdate(
            """
            UPDATE portfolio_copy
            SET version = :version, condition = :condition, grading_company = :gradingCompany,
                grading_grade = :gradingGrade, grading_number = :gradingNumber, removed_at = :removedAt, rev = :revision
            WHERE user_id = :userId AND id = :id
            """,
            rows.toTypedArray(),
        )
    }

    /**
     * Gives another user all that the user has or had, but for what was moved from them before. One that the other user has a
     * row for is written over: it was moved from them, or they have removed it. The database does it all, whatever the size.
     */
    fun copyToUser(
        fromUserId: String,
        toUserId: String,
        change: Change,
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition, grading_company, grading_grade,
                grading_number, added_at, removed_at, rev)
            SELECT :toUserId, id, card_id, card, version, condition, grading_company, grading_grade,
                grading_number, added_at, removed_at, :revision
            FROM portfolio_copy
            WHERE user_id = :fromUserId AND removed_at IS DISTINCT FROM $MOVED_AWAY
            ON CONFLICT (user_id, id) DO UPDATE SET
                card_id = excluded.card_id, card = excluded.card, version = excluded.version,
                condition = excluded.condition, grading_company = excluded.grading_company,
                grading_grade = excluded.grading_grade, grading_number = excluded.grading_number, added_at = excluded.added_at, removed_at = excluded.removed_at,
                rev = excluded.rev
            """,
            MapSqlParameterSource()
                .addValue("fromUserId", fromUserId)
                .addValue("toUserId", toUserId)
                .addValue("revision", change.revision),
        )
    }

    /** Of two with the same time, only the first is kept. */
    fun insertPast(
        userId: String,
        past: List<PastCopy>,
    ) {
        val rows =
            past.map { copy ->
                MapSqlParameterSource()
                    .addValue("userId", userId)
                    .addValue("copyId", copy.copyId)
                    .addValue("untilAt", copy.untilAt)
                    .addValue("version", copy.version)
                    .addValue("condition", copy.condition.toText())
                    .addValue("gradingCompany", copy.gradingCompany, Types.VARCHAR)
                    .addValue("gradingGrade", copy.gradingGrade, Types.VARCHAR)
            }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO portfolio_copy_past (user_id, copy_id, until_at, version, condition, grading_company, grading_grade)
            VALUES (:userId, :copyId, :untilAt, :version, :condition, :gradingCompany, :gradingGrade)
            ON CONFLICT DO NOTHING
            """,
            rows.toTypedArray(),
        )
    }

    private fun insertPart(
        userId: String,
        copies: List<NewCopy>,
        change: Change,
    ) {
        val rows =
            copies.map { copy ->
                MapSqlParameterSource()
                    .addValue("userId", userId)
                    .addValue("id", copy.id)
                    .addValue("cardId", copy.card.id)
                    .addValue("card", json.writeValueAsString(copy.card))
                    .addState(copy.state)
                    .addValue("addedAt", copy.addedAt)
                    .addValue("revision", change.revision)
            }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition, grading_company, grading_grade,
                grading_number, added_at, removed_at, rev)
            VALUES (:userId, :id, :cardId, :card, :version, :condition, :gradingCompany, :gradingGrade,
                :gradingNumber, :addedAt, :removedAt, :revision)
            """,
            rows.toTypedArray(),
        )
    }

    /** With the types, so that the driver needn't ask the database what kind of nothing an empty value is. */
    private fun MapSqlParameterSource.addState(state: CopyState) =
        addValue("version", state.version)
            .addValue("condition", state.condition.toText())
            .addValue("gradingCompany", state.grading?.company, Types.VARCHAR)
            .addValue("gradingGrade", state.grading?.grade, Types.VARCHAR)
            .addValue("gradingNumber", state.grading?.number, Types.VARCHAR)
            .addValue("removedAt", state.removedAt, Types.BIGINT)
}
