package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.catalog.writeText
import jakarta.servlet.http.HttpServletResponse
import java.io.Writer

/** Lists for a spreadsheet, written while they are made. */
class Csv private constructor(private val out: Writer) {
    fun line(vararg cells: Any?) {
        out.write(cells.joinToString(",", postfix = "\r\n") { cell(it?.toString().orEmpty()) })
    }

    companion object {
        /** @param name of the file, only of what an address can have */
        fun send(response: HttpServletResponse, name: String, write: (Csv) -> Unit) {
            response.setHeader("Content-Disposition", "attachment; filename=\"$name.csv\"")
            response.writeText("text/csv") { out ->
                out.write("\uFEFF") // without it, Excel doesn't read Japanese and Chinese as what they are
                write(Csv(out))
            }
        }

        /**
         * A text that begins like a formula would be run by the spreadsheet, and it comes from elsewhere. With a `'` in front it is only text. The wide forms count
         * as well, as some spreadsheets take them for the same.
         */
        fun cell(text: String): String {
            val line = text.replace(Regex("\\p{Cc}+"), " ")
            val safe = if (line.trimStart().firstOrNull()?.let { it in "=+-@＝＋－＠" } == true) "'$line" else line
            return if (safe.any { it in "\",;" }) "\"${safe.replace("\"", "\"\"")}\"" else safe
        }
    }
}
