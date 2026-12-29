package dk.frankbille.kortopia.contract.access

import dk.frankbille.kortopia.contract.kept.KeptFile
import java.nio.file.Files

/** The kept table of who may do what: a line for each address, with the status and the code that each [Caller] gets. */
object AccessTable {

    private const val BETWEEN = " | "

    fun write(rows: Map<String, List<String>>): String {
        val header = listOf("") + Caller.entries.map { it.title }
        val lines = listOf(header) + rows.map { (request, cells) -> listOf(request) + cells }
        val widths = header.indices.map { column -> lines.maxOf { it[column].length } }
        return lines.joinToString("\n") { line ->
            line.mapIndexed { column, cell -> cell.padEnd(widths[column]) }.joinToString(BETWEEN).trimEnd()
        }
    }

    /** The statuses in a kept table, for each `GET /api/v1/...`. */
    fun statuses(name: String): Map<String, Set<Int>> =
        Files.readAllLines(KeptFile.FOLDER.resolve("$name.txt"))
            .drop(1)
            .associate { line ->
                val cells = line.split(BETWEEN.trim()).map { it.trim() }
                cells.first() to cells.drop(1).map { it.substringBefore(' ').toInt() }.toSet()
            }
}
