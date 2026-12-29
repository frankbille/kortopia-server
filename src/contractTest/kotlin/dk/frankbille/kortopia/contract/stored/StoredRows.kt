package dk.frankbille.kortopia.contract.stored

import dk.frankbille.kortopia.contract.server.TestDatabase

/** Everything that is in the database, but for Flyway's own table. */
class StoredRows(
    private val database: TestDatabase,
) {

    /** Each table by its name, with its rows in a fixed order. */
    fun byTable(): Map<String, List<Map<String, Any?>>> =
        DatabaseDescription(database).tables().associateWith { table ->
            database.rows("SELECT * FROM $table").sortedBy { it.toString() }
        }

    /**
     * As a text that a person can read, with a line for each value.
     *
     * @param hide replaces what is new each time. It gets the table, the row and the column
     */
    fun text(hide: (String, Map<String, Any?>, String) -> String): String =
        buildString {
            for ((table, rows) in byTable()) {
                appendLine("table $table")
                // Ordered by what is shown, because an id that is new each time would order them in another way each
                // time.
                rows.map { row -> shown(table, row, hide) }
                    .sorted()
                    .forEach { appendLine(it) }
                appendLine()
            }
        }

    private fun shown(
        table: String,
        row: Map<String, Any?>,
        hide: (String, Map<String, Any?>, String) -> String,
    ): String =
        row.keys.joinToString("\n", prefix = "  a row\n") { column ->
            "    $column: ${hide(table, row, column)}"
        }
}
