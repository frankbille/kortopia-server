package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper

/**
 * Counts over all cards, where they are. Counting is done each time, so it can't be wrong; what that costs is in
 * docs/MEASUREMENTS.md.
 */
@Repository
class CatalogStatisticsRepository(
    private val jdbcTemplate: NamedParameterJdbcTemplate,
    private val objectMapper: ObjectMapper,
) {

    /** @param printedSizes by the id of the set */
    fun countAllSets(printedSizes: Map<String, Long>): List<SetCardCounts> =
        count(printedSizes, cards = "TRUE", series = "TRUE", parameters = emptyMap())

    fun countSetsOfLanguage(
        language: String,
        printedSizes: Map<String, Long>,
    ): List<SetCardCounts> =
        count(
            printedSizes,
            cards = "card.language = :language",
            series = "series.language = :language",
            parameters = mapOf("language" to language),
        )

    fun countSet(
        setId: String,
        printedSize: Long,
    ): List<SetCardCounts> =
        count(
            mapOf(setId to printedSize),
            cards = "card.set_id = :setId",
            series = "series.card_id IN (SELECT id FROM card WHERE set_id = :setId)",
            parameters = mapOf("setId" to setId),
        )

    /**
     * A line for each set that has cards. A set has more cards than its printed size when some have a higher number,
     * and can still lack one below it. So it is the numbers from 1 to the printed size that are looked for, each
     * counted once. Where no card's number is a plain one, nothing can be compared.
     *
     * The printed sizes are given to the database, as it would have to read the JSON of a set for each card, and
     * PostgreSQL refuses some of what may be in it.
     *
     * `priced` has each card a source has said something about, with 1 if it has a price now, 0 if it had one before,
     * and nothing if it never did. Only for a price that is empty now does it look in the history, from its first day
     * until there is an amount: normally that is the first row. It is written so that PostgreSQL can't choose to read
     * all of the history instead, as it may with EXISTS.
     *
     * Fingerprints of the newest method are counted: a card has one row of a method, so none is counted twice.
     *
     * [cards] and [series] are written here, and never made of what was asked for.
     */
    private fun count(
        printedSizes: Map<String, Long>,
        cards: String,
        series: String,
        parameters: Map<String, Any>,
    ): List<SetCardCounts> {
        val sizes = objectMapper.writeValueAsString(printedSizes.map { listOf(it.key, it.value) })
        return jdbcTemplate.query(
            """
            WITH printed_size AS MATERIALIZED (
                SELECT value ->> 0 AS set_id, CAST(value ->> 1 AS INTEGER) AS size
                FROM jsonb_array_elements(CAST(:printedSizes AS jsonb))
            )
            SELECT card.set_id,
                COUNT(*) AS cards,
                SUM(CASE WHEN card.small_image IS NULL AND card.large_image IS NULL THEN 0 ELSE 1 END) AS pictures,
                COALESCE(SUM(priced.is_priced), 0) AS prices,
                COUNT(priced.is_priced) - COALESCE(SUM(priced.is_priced), 0) AS lost,
                COUNT(DISTINCT CASE WHEN card_index.number >= 1 AND card_index.number <= printed_size.size
                    THEN card_index.number END) AS found,
                COUNT(card_index.number) AS plain_numbers,
                COUNT(fingerprint.card_id) AS fingerprints
            FROM card
            JOIN printed_size ON printed_size.set_id = card.set_id
            LEFT JOIN card_index ON card_index.card_id = card.id
            LEFT JOIN (
                SELECT series.card_id, MAX(CASE
                        WHEN series.market IS NOT NULL OR series.low IS NOT NULL
                            THEN CASE WHEN series.day > source.day - ${PriceNow.DAYS_UNTIL_STOPPED} THEN 1 ELSE 0 END
                        WHEN (
                            SELECT point.day FROM price_point point
                            WHERE point.series_id = series.id
                                AND (point.market IS NOT NULL OR point.low IS NOT NULL)
                            ORDER BY point.day LIMIT 1
                        ) IS NOT NULL THEN 0
                    END) AS is_priced
                FROM price_series series
                JOIN price_source source ON source.source = series.source AND source.currency = series.currency
                WHERE $series
                GROUP BY series.card_id
            ) priced ON priced.card_id = card.id
            LEFT JOIN card_fingerprint fingerprint ON fingerprint.method = :method AND fingerprint.card_id = card.id
                AND fingerprint.amount > 0
            WHERE card.removed = FALSE AND $cards
            GROUP BY card.set_id
            """,
            parameters + ("printedSizes" to sizes) + ("method" to FingerprintMethod.NEWEST.id),
        ) { row, _ ->
            SetCardCounts(
                setId = row.getString("set_id"),
                cards = row.getLong("cards"),
                pictures = row.getLong("pictures"),
                prices = row.getLong("prices"),
                lost = row.getLong("lost"),
                plainNumbers = row.getLong("plain_numbers"),
                found = row.getLong("found"),
                fingerprints = row.getLong("fingerprints"),
            )
        }
    }
}
