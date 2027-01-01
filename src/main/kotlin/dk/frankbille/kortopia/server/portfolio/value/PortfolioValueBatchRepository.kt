package dk.frankbille.kortopia.server.portfolio.value

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Types

private const val DAYS_AT_A_TIME = 1000

/** Writes many days at once, which JPA is slow at: a portfolio can have years of them. */
@Repository
class PortfolioValueBatchRepository(
    private val jdbcTemplate: NamedParameterJdbcTemplate,
) {

    /** Adds days, and changes those that are there. */
    fun saveDays(
        userId: String,
        days: List<ValueDay>,
        revision: Long,
    ) = days
        .chunked(DAYS_AT_A_TIME)
        .forEach { savePart(userId, it, revision) }

    /** As [saveDays], for the days with graded prices. */
    fun saveGradedDays(
        userId: String,
        days: List<GradedDayRow>,
        revision: Long,
    ) = days
        .chunked(DAYS_AT_A_TIME)
        .forEach { saveGradedPart(userId, it, revision) }

    private fun savePart(
        userId: String,
        days: List<ValueDay>,
        revision: Long,
    ) {
        val rows = days.map { describe(userId, it, revision) }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO portfolio_value
                (user_id, source, currency, day, value, copies, unpriced, older_price, from_prices, from_cards, rev)
            VALUES
                (:userId, :source, :currency, :day, :value, :copies, :unpriced, :olderPrice, :fromPrices, :fromCards,
                    :revision)
            ON CONFLICT (user_id, source, currency, day) DO UPDATE SET
                value = excluded.value, copies = excluded.copies, unpriced = excluded.unpriced,
                older_price = excluded.older_price, from_prices = excluded.from_prices,
                from_cards = excluded.from_cards, rev = excluded.rev
            """,
            rows.toTypedArray(),
        )
    }

    private fun saveGradedPart(
        userId: String,
        days: List<GradedDayRow>,
        revision: Long,
    ) {
        val rows = days.map { describe(userId, it.day, revision).addValue("graded", it.graded) }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO portfolio_graded_value
                (user_id, source, currency, day, value, copies, unpriced, older_price, from_prices, from_cards, graded,
                    rev)
            VALUES
                (:userId, :source, :currency, :day, :value, :copies, :unpriced, :olderPrice, :fromPrices, :fromCards,
                    :graded, :revision)
            ON CONFLICT (user_id, source, currency, day) DO UPDATE SET
                value = excluded.value, copies = excluded.copies, unpriced = excluded.unpriced,
                older_price = excluded.older_price, from_prices = excluded.from_prices,
                from_cards = excluded.from_cards, graded = excluded.graded, rev = excluded.rev
            """,
            rows.toTypedArray(),
        )
    }

    private fun describe(
        userId: String,
        day: ValueDay,
        revision: Long,
    ) = MapSqlParameterSource()
        .addValue("userId", userId)
        .addValue("source", day.source)
        .addValue("currency", day.currency)
        .addValue("day", day.day)
        .addValue("value", day.value)
        .addValue("copies", day.copies)
        .addValue("unpriced", day.unpriced)
        .addValue("olderPrice", day.olderPrice)
        // With the type, so that the driver needn't ask the database what kind of nothing it is.
        .addValue("fromPrices", day.fromPrices, Types.BIGINT)
        .addValue("fromCards", day.fromCards, Types.BIGINT)
        .addValue("revision", revision)
}
