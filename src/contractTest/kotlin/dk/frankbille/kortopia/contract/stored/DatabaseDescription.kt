package dk.frankbille.kortopia.contract.stored

import dk.frankbille.kortopia.contract.server.TestDatabase

/**
 * What PostgreSQL itself says is in a database: tables, columns, types, defaults, constraints, indexes, and the
 * migrations that made them.
 */
class DatabaseDescription(
    private val database: TestDatabase,
) {

    fun text(): String =
        buildString {
            for (table in tables()) {
                appendLine("table $table")
                columns(table).forEach { appendLine("    $it") }
                constraints(table).forEach { appendLine("  $it") }
                indexes(table).forEach { appendLine("  $it") }
                appendLine()
            }
            appendLine("anything else, such as sequences, views, triggers and functions")
            others().ifEmpty { listOf("none") }.forEach { appendLine("  $it") }
            appendLine()
            appendLine("migrations, with Flyway's checksum of each")
            migrations().forEach { appendLine("  $it") }
        }

    fun tables(): List<String> =
        texts(
            """
            SELECT relname
            FROM pg_class
            WHERE relnamespace = 'public'::regnamespace AND relkind IN ('r', 'p') AND relname <> 'flyway_schema_history'
            ORDER BY relname
            """,
        )

    private fun columns(table: String): List<String> =
        texts(
            """
            SELECT concat_ws(' ',
                rpad(attname, 15),
                format_type(atttypid, atttypmod),
                CASE WHEN attnotnull THEN 'not null' END,
                'default ' || pg_get_expr(adbin, adrelid),
                CASE WHEN attidentity <> '' THEN 'identity' END,
                CASE WHEN attgenerated <> '' THEN 'generated' END,
                CASE WHEN attcollation NOT IN (0, 100) THEN 'collation ' || attcollation::regcollation END)
            FROM pg_attribute
            LEFT JOIN pg_attrdef ON adrelid = attrelid AND adnum = attnum
            WHERE attrelid = ?::regclass AND attnum > 0 AND NOT attisdropped
            ORDER BY attnum
            """,
            table,
        )

    /** PostgreSQL also has one for each column that is `not null`, which is said with the column. */
    private fun constraints(table: String): List<String> =
        texts(
            """
            SELECT 'constraint ' || conname || ': ' || pg_get_constraintdef(oid)
            FROM pg_constraint
            WHERE conrelid = ?::regclass AND contype <> 'n'
            ORDER BY conname
            """,
            table,
        )

    private fun indexes(table: String): List<String> =
        texts(
            """
            SELECT 'index ' || indexrelid::regclass || ': ' || pg_get_indexdef(indexrelid)
            FROM pg_index
            WHERE indrelid = ?::regclass
            ORDER BY indexrelid::regclass::text
            """,
            table,
        )

    private fun others(): List<String> =
        texts(
            """
            SELECT 'relation ' || relname || ' of kind ' || relkind::text
            FROM pg_class
            WHERE relnamespace = 'public'::regnamespace AND relkind NOT IN ('r', 'p', 'i', 'I', 't')
            UNION ALL
            SELECT 'function ' || proname FROM pg_proc WHERE pronamespace = 'public'::regnamespace
            UNION ALL
            SELECT 'trigger ' || tgname FROM pg_trigger WHERE NOT tgisinternal
            UNION ALL
            SELECT 'type ' || typname
            FROM pg_type
            WHERE typnamespace = 'public'::regnamespace AND typtype IN ('d', 'e', 'r')
            UNION ALL
            SELECT 'extension ' || extname FROM pg_extension WHERE extname <> 'plpgsql'
            UNION ALL
            SELECT 'schema ' || nspname
            FROM pg_namespace
            WHERE nspname NOT LIKE 'pg\_%' AND nspname NOT IN ('public', 'information_schema')
            ORDER BY 1
            """,
        )

    private fun migrations(): List<String> =
        texts(
            """
            SELECT concat_ws(' ', script, checksum, CASE WHEN success THEN 'done' ELSE 'failed' END)
            FROM flyway_schema_history
            ORDER BY version::int
            """,
        )

    private fun texts(
        sql: String,
        vararg values: Any,
    ): List<String> =
        database.rows(sql.trimIndent(), *values).map { it.values.single().toString() }
}
