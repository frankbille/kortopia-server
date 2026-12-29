package dk.frankbille.kortopia.server.card.index

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Types

/** Writes many rows at once, which JPA is slow at. */
@Repository
class CardIndexBatchRepository(
    private val jdbcTemplate: NamedParameterJdbcTemplate,
) {

    /** By the id of the card. */
    fun save(indexedCards: Map<String, IndexedCard>) {
        val rows =
            indexedCards.map { (cardId, indexedCard) ->
                MapSqlParameterSource()
                    .addValue("cardId", cardId)
                    .addValue("names", indexedCard.names)
                    .addValue("keys", indexedCard.keys)
                    .addValue("number", indexedCard.number, Types.INTEGER)
            }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO card_index (card_id, names, keys, number)
            VALUES (:cardId, :names, :keys, :number)
            ON CONFLICT (card_id) DO UPDATE
            SET names = excluded.names, keys = excluded.keys, number = excluded.number
            """,
            rows.toTypedArray(),
        )
    }
}
