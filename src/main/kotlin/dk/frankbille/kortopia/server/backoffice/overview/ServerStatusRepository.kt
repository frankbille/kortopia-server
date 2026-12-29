package dk.frankbille.kortopia.server.backoffice.overview

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

/** What PostgreSQL knows about itself: sizes, and rough counts. */
@Repository
class ServerStatusRepository(
    private val jdbcTemplate: NamedParameterJdbcTemplate,
) {

    /**
     * Counts no further than [most]. It is SQL, as HQL only takes a limit here with an order, and to sort all of
     * `price_point` is what must not happen.
     */
    fun countPricePointsUpTo(most: Long): Long =
        jdbcTemplate
            .queryForObject(
                "SELECT COUNT(*) FROM (SELECT 1 FROM price_point LIMIT :most) counted",
                mapOf("most" to most),
                Long::class.java,
            )!!

    /**
     * From the rows for each page at the last ANALYZE, and how many pages there are now. Null before the first ANALYZE.
     */
    fun findRoughPricePointCount(): Long? =
        jdbcTemplate
            .query(
                """
                SELECT CAST(
                    CAST(reltuples AS double precision) / relpages
                        * (pg_relation_size(oid) / CAST(current_setting('block_size') AS integer))
                    AS bigint
                ) AS rough_count
                FROM pg_class
                WHERE oid = CAST('price_point' AS regclass) AND reltuples >= 0 AND relpages > 0
                """,
                emptyMap<String, Any>(),
            ) { row, _ -> row.getLong("rough_count") }
            .firstOrNull()

    fun findDatabaseBytes(): Long =
        jdbcTemplate
            .queryForObject(
                "SELECT pg_database_size(current_database())",
                emptyMap<String, Any>(),
                Long::class.java,
            )!!
}
