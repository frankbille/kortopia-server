package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.web.writeText
import jakarta.servlet.http.HttpServletResponse
import java.io.Writer

/** Lists for a spreadsheet, written while they are made. */
class Csv private constructor(
    private val writer: Writer,
) {

    fun writeLine(vararg cells: Any?) {
        writer.write(cells.joinToString(",", postfix = "\r\n") { escapeCell(it?.toString().orEmpty()) })
    }

    companion object {

        private val CONTROL_CHARACTERS = Regex("\\p{Cc}+")

        /** @param name of the file, only of what an address can have */
        fun send(
            response: HttpServletResponse,
            name: String,
            write: (Csv) -> Unit,
        ) {
            response.setHeader("Content-Disposition", "attachment; filename=\"$name.csv\"")
            response.writeText("text/csv") { writer ->
                // Without it, Excel doesn't read Japanese and Chinese as what they are.
                writer.write("\uFEFF")
                write(Csv(writer))
            }
        }

        /**
         * A text that begins like a formula would be run by the spreadsheet, and it comes from elsewhere. With a `'` in
         * front it is only text. The wide forms count as well, as some spreadsheets take them for the same.
         */
        fun escapeCell(text: String): String {
            val line = text.replace(CONTROL_CHARACTERS, " ")
            val isFormula =
                line
                    .trimStart()
                    .firstOrNull()
                    ?.let { it in "=+-@＝＋－＠" } == true
            val safe = if (isFormula) "'$line" else line
            return if (safe.any { it in "\",;" }) "\"${safe.replace("\"", "\"\"")}\"" else safe
        }
    }
}
