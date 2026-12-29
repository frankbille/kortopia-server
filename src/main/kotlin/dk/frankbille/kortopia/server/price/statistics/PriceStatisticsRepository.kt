package dk.frankbille.kortopia.server.price.statistics

import dk.frankbille.kortopia.server.price.PriceSourceId
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

/** No day has this number. */
private const val NO_DAY = -1_000_000_000

/** The prices of one day, with what a card is worth as in the app. */
private const val PRICES_OF_THE_DAY =
    "(SELECT series_id, market, COALESCE(market, low) AS worth FROM price_point WHERE day = :day)"
private const val PRICES_OF_THE_DAY_BEFORE =
    "(SELECT series_id, market, COALESCE(market, low) AS worth FROM price_point WHERE day = :dayBefore)"

/** Adds up all prices of a day, where they are. */
@Repository
class PriceStatisticsRepository(
    private val jdbcTemplate: NamedParameterJdbcTemplate,
) {

    /** For each language. */
    fun calculateTotals(
        sourceId: PriceSourceId,
        day: Int,
        dayBefore: Int?,
    ): List<PriceDayTotal> =
        jdbcTemplate.query(
            """
            SELECT series.language, COUNT(*) AS prices, SUM(today.worth) AS value,
                COUNT(before.worth) AS compared,
                COUNT(CASE WHEN today.worth > before.worth THEN 1 END) AS rose,
                COUNT(CASE WHEN today.worth < before.worth THEN 1 END) AS fell,
                COALESCE(SUM(today.worth - before.worth), 0) AS from_prices
            FROM $PRICES_OF_THE_DAY today
            JOIN price_series series ON series.id = today.series_id
            JOIN card ON card.id = series.card_id
            LEFT JOIN $PRICES_OF_THE_DAY_BEFORE before ON before.series_id = today.series_id
            WHERE today.worth IS NOT NULL AND series.source = :source AND series.currency = :currency
                AND card.removed = FALSE
            GROUP BY series.language
            """,
            parametersOf(sourceId, day, dayBefore ?: NO_DAY),
        ) { row, _ ->
            PriceDayTotal(
                id = PriceDayTotalId(sourceId.source, sourceId.currency, day, row.getString("language")),
                dayBefore = dayBefore,
                prices = row.getInt("prices"),
                value = row.getLong("value"),
                compared = row.getInt("compared"),
                rose = row.getInt("rose"),
                fell = row.getInt("fell"),
                fromPrices = row.getLong("from_prices"),
            )
        }

    fun findJumps(
        sourceId: PriceSourceId,
        day: Int,
        dayBefore: Int,
    ): List<PriceJump> =
        jdbcTemplate.query(
            """
            SELECT today.series_id, before.worth AS amount_before, before.market IS NULL AS offer_before,
                today.worth AS amount, today.market IS NULL AS offer
            FROM $PRICES_OF_THE_DAY today
            JOIN $PRICES_OF_THE_DAY_BEFORE before ON before.series_id = today.series_id
            JOIN price_series series ON series.id = today.series_id
            JOIN card ON card.id = series.card_id
            WHERE ${JumpRule.inSql(before = "before.worth", after = "today.worth")}
                AND series.source = :source AND series.currency = :currency AND card.removed = FALSE
            """,
            parametersOf(sourceId, day, dayBefore),
        ) { row, _ ->
            PriceJump(
                id = PriceJumpId(day, row.getInt("series_id")),
                dayBefore = dayBefore,
                amountBefore = row.getInt("amount_before"),
                isOfferBefore = row.getBoolean("offer_before"),
                amount = row.getInt("amount"),
                isOffer = row.getBoolean("offer"),
            )
        }

    /**
     * Marks all days these cards have prices for. In the order of the days, as everybody who takes several of them, so
     * that two can't wait for each other.
     */
    fun markDaysOfCards(cardIds: Collection<String>) {
        jdbcTemplate.update(
            """
            INSERT INTO price_day_work (day, todo, follow, marks, done_at)
            SELECT DISTINCT point.day, TRUE, TRUE, 1, 0
            FROM price_series series JOIN price_point point ON point.series_id = series.id
            WHERE series.card_id IN (:cardIds)
            ORDER BY point.day
            ON CONFLICT (day) DO UPDATE SET todo = TRUE, follow = TRUE, marks = price_day_work.marks + 1
            """,
            mapOf("cardIds" to cardIds),
        )
    }

    /** Marks the days with prices that nobody has marked. It jumps from one day to the next in the index. */
    fun markForgottenDays() {
        jdbcTemplate.update(
            """
            INSERT INTO price_day_work (day, todo, follow, marks, done_at)
            WITH RECURSIVE known_day(day) AS (
                SELECT MIN(day) FROM price_point
                UNION ALL
                SELECT (SELECT MIN(point.day) FROM price_point point WHERE point.day > known_day.day)
                FROM known_day WHERE known_day.day IS NOT NULL
            )
            SELECT day, TRUE, FALSE, 1, 0 FROM known_day WHERE day IS NOT NULL ORDER BY day
            ON CONFLICT (day) DO NOTHING
            """,
            emptyMap<String, Any>(),
        )
    }

    private fun parametersOf(
        sourceId: PriceSourceId,
        day: Int,
        dayBefore: Int,
    ) = mapOf(
        "source" to sourceId.source,
        "currency" to sourceId.currency,
        "day" to day,
        "dayBefore" to dayBefore,
    )
}
