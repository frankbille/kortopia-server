package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.card.languageOf
import dk.frankbille.kortopia.server.price.PriceAmounts
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Types

/** Writes many rows at once, which JPA is slow at: a delivery can have 500,000 prices. */
@Repository
class PriceBatchRepository(
    private val jdbcTemplate: NamedParameterJdbcTemplate,
) {

    /** Adds series, and changes the latest price of those that are there. */
    fun saveLatestPrices(
        prices: List<StoredPrice>,
        priceDay: PriceDay,
    ) {
        val rows =
            prices.map { price ->
                MapSqlParameterSource()
                    .addValue("id", price.seriesId)
                    .addValue("cardId", price.key.cardId)
                    .addValue("language", languageOf(price.key.cardId))
                    .addValue("version", price.key.version)
                    .addValue("source", priceDay.source)
                    .addValue("currency", priceDay.currency)
                    .addValue("day", price.day)
                    .addAmounts(price.amounts)
                    .addValue("revision", price.revision)
            }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO price_series (id, card_id, language, version, source, currency, day, market, low, rev)
            VALUES (:id, :cardId, :language, :version, :source, :currency, :day, :market, :low, :revision)
            ON CONFLICT (id) DO UPDATE
            SET day = excluded.day, market = excluded.market, low = excluded.low, rev = excluded.rev
            """,
            rows.toTypedArray(),
        )
    }

    fun savePoints(
        points: List<StoredPoint>,
        priceDay: PriceDay,
    ) {
        val rows =
            points.map { point ->
                MapSqlParameterSource()
                    .addValue("seriesId", point.seriesId)
                    .addValue("day", priceDay.epochDay)
                    .addAmounts(point.amounts)
            }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO price_point (series_id, day, market, low)
            VALUES (:seriesId, :day, :market, :low)
            ON CONFLICT (series_id, day) DO UPDATE SET market = excluded.market, low = excluded.low
            """,
            rows.toTypedArray(),
        )
    }

    /** As [saveLatestPrices], for prices with a company and a grade. */
    fun saveLatestGradedPrices(
        prices: List<StoredPrice>,
        priceDay: PriceDay,
    ) {
        val rows =
            prices.map { price ->
                val grade = requireNotNull(price.key.grade)
                MapSqlParameterSource()
                    .addValue("id", price.seriesId)
                    .addValue("cardId", price.key.cardId)
                    .addValue("version", price.key.version)
                    .addValue("company", grade.company)
                    .addValue("grade", grade.grade)
                    .addValue("source", priceDay.source)
                    .addValue("currency", priceDay.currency)
                    .addValue("day", price.day)
                    .addAmounts(price.amounts)
                    .addValue("revision", price.revision)
            }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO graded_price_series (id, card_id, version, company, grade, source, currency, day, market, low, rev)
            VALUES (:id, :cardId, :version, :company, :grade, :source, :currency, :day, :market, :low, :revision)
            ON CONFLICT (id) DO UPDATE
            SET day = excluded.day, market = excluded.market, low = excluded.low, rev = excluded.rev
            """,
            rows.toTypedArray(),
        )
    }

    fun saveGradedPoints(
        points: List<StoredPoint>,
        priceDay: PriceDay,
    ) {
        val rows =
            points.map { point ->
                MapSqlParameterSource()
                    .addValue("seriesId", point.seriesId)
                    .addValue("day", priceDay.epochDay)
                    .addAmounts(point.amounts)
            }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO graded_price_point (series_id, day, market, low)
            VALUES (:seriesId, :day, :market, :low)
            ON CONFLICT (series_id, day) DO UPDATE SET market = excluded.market, low = excluded.low
            """,
            rows.toTypedArray(),
        )
    }

    /** With the type, so that the driver needn't ask the database what kind of nothing an empty amount is. */
    private fun MapSqlParameterSource.addAmounts(amounts: PriceAmounts) =
        addValue("market", amounts.market, Types.INTEGER)
            .addValue("low", amounts.low, Types.INTEGER)
}
