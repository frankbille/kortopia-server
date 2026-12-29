package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.card.languageOf
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

/** Writes many rows at once, which JPA is slow at. */
@Repository
class CardBatchRepository(
    private val jdbcTemplate: NamedParameterJdbcTemplate,
) {

    /** Adds cards, changes them, and brings back those that were removed. Their pictures stay as they are. */
    fun saveCards(
        cards: Map<String, DeliveredCardContent>,
        revision: Long,
        updatedAt: Long,
    ) {
        val rows =
            cards.map { (cardId, content) ->
                MapSqlParameterSource()
                    .addValue("id", cardId)
                    .addValue("setId", content.setId)
                    .addValue("language", languageOf(cardId))
                    .addValue("position", content.position)
                    .addValue("body", content.body)
                    .addValue("details", content.details)
                    .addValue("revision", revision)
                    .addValue("updatedAt", updatedAt)
            }
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO card (id, set_id, language, position, body, details, removed, rev, updated_at)
            VALUES (:id, :setId, :language, :position, :body, :details, FALSE, :revision, :updatedAt)
            ON CONFLICT (id) DO UPDATE
            SET set_id = excluded.set_id, position = excluded.position, body = excluded.body,
                details = excluded.details, removed = excluded.removed, rev = excluded.rev,
                updated_at = excluded.updated_at
            """,
            rows.toTypedArray(),
        )
    }
}
