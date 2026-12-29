package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.synckey.Deliverer
import dk.frankbille.kortopia.server.web.invalid
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.io.Writer
import java.sql.ResultSet
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

const val NDJSON = "application/x-ndjson"

/** Writes all rows of a table as lines, a page at a time, in the order of the id. */
fun Database.writeLines(response: HttpServletResponse, select: String, line: (ResultSet) -> String) {
    response.writeText(NDJSON) { out: Writer ->
        var after = ""
        do {
            val page = jdbc.query("$select WHERE id > ? ORDER BY id LIMIT 5000", { rs, _ -> rs.getString(1) to line(rs) }, after)
            page.forEach { out.write(it.second); out.write("\n") }
            after = page.lastOrNull()?.first ?: break
        } while (page.size == 5000)
    }
}

private fun removedField(rs: ResultSet, column: Int) = if (rs.getBoolean(column)) "\"removed\":true" else ""

@RestController
@RequestMapping("/api/v1/ingest")
class DeliveryApi(private val db: Database, private val deliveries: Deliveries, private val setsAndCards: SetsAndCards) {
    @PostMapping("/sets")
    fun sets(
        @RequestParam(defaultValue = "false") strict: Boolean,
        @RequestParam(defaultValue = "100") allowRemovals: Int,
        @AuthenticationPrincipal me: Deliverer,
        request: HttpServletRequest,
    ) = deliveries.receive("sets", me) { setsAndCards.deliverSets(request, it, strict, atLeastZero(allowRemovals)) }.answer()

    @PostMapping("/cards")
    fun cards(
        @RequestParam(defaultValue = "false") strict: Boolean,
        @RequestParam(defaultValue = "100") allowRemovals: Int,
        @AuthenticationPrincipal me: Deliverer,
        request: HttpServletRequest,
    ) = deliveries.receive("cards", me) { setsAndCards.deliverCards(request, it, strict, atLeastZero(allowRemovals)) }.answer()

    @GetMapping("/sets")
    fun listSets(response: HttpServletResponse) = db.writeLines(response, "SELECT id, body, removed FROM card_set") { rs ->
        extend(rs.getString(2), removedField(rs, 3))
    }

    @GetMapping("/cards")
    fun listCards(response: HttpServletResponse) =
        db.writeLines(response, "SELECT id, body, position, details, removed FROM card") { rs ->
            val more = listOf("\"position\":${rs.getInt(3)}", fieldsOf(rs.getString(4)), removedField(rs, 5))
            extend(rs.getString(2), more.filter { it.isNotEmpty() }.joinToString(","))
        }

    private fun atLeastZero(allowRemovals: Int): Int {
        if (allowRemovals < 0) throw invalid("allowRemovals can't be less than 0")
        return allowRemovals
    }
}
