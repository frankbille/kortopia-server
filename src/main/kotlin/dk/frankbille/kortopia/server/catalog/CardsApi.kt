package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.web.invalid
import dk.frankbille.kortopia.server.web.notFound
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.ObjectMapper

data class CardIds(val ids: List<String>) {
    fun checked(): List<String> {
        if (ids.size > 1000 || !ids.all(::isId)) throw invalid("Send at most 1000 card ids")
        return ids.distinct()
    }
}

/** A set or a card on its way into `/changes/cards`. [json] is left out for one that is removed. */
private class Changed(val rev: Long, val isCard: Boolean, val id: String, val json: String?)

@RestController
@RequestMapping("/api/v1")
class CardsApi(
    private val db: Database,
    private val feeds: FeedService,
    private val cursors: CursorService,
    private val json: ObjectMapper,
    settings: KortopiaProperties,
) {
    private val caching = if (settings.publicCatalog) "public, no-cache" else "private, no-cache"

    @GetMapping("/changes/cards")
    fun changes(
        @RequestParam cursor: String?,
        @RequestParam language: List<String>?,
        @RequestParam limit: Int?,
        response: HttpServletResponse,
    ) {
        val asked = asked("cards", language, limit)
        val head = feeds.findLastRevision(FeedName.CARDS)
        val from = cursors.read(asked.scope, cursor, head)
        // Within one change all sets come first, then all cards. The key says which of the two, and the id.
        if (from.key.isNotEmpty() && (from.key[0] !in "01" || '\u0000' in from.key)) throw invalid("The cursor isn't one from this server")
        val afterCards = from.key.startsWith("1")
        val withRemoved = !cursor.isNullOrEmpty()

        val sets = rows(
            "SELECT rev, id, body, removed FROM card_set", asked, head, withRemoved,
            if (afterCards) Position(from.revision + 1, "") else from, if (afterCards) "" else from.key.drop(1),
        ) { rs -> Changed(rs.getLong(1), false, rs.getString(2), rs.getString(3).takeUnless { rs.getBoolean(4) }) }
        val cards = rows(
            "SELECT rev, id, body, removed, small_image, large_image FROM card", asked, head, withRemoved,
            from, if (afterCards) from.key.drop(1) else "",
        ) { rs ->
            val body = if (rs.getBoolean(4)) null else cardJson(rs.getString(3), rs.getString(5), rs.getString(6))
            Changed(rs.getLong(1), true, rs.getString(2), body)
        }

        // Both are in order already, and a stable sort keeps the order of the ids as the database has it.
        val all = (sets + cards).sortedWith(compareBy<Changed> { it.rev }.thenBy { it.isCard })
        val page = all.take(asked.limit)
        val more = all.size > page.size
        val next = if (more) page.last().let { Position(it.rev, (if (it.isCard) "1" else "0") + it.id) } else Position.after(head)

        response.writeText { out ->
            out.write("{\"cursor\":${json.writeValueAsString(cursors.write(asked.scope, next))},\"more\":$more,\"sets\":")
            out.array(page.mapNotNull { if (it.isCard) null else it.json })
            out.write(",\"cards\":")
            out.array(page.mapNotNull { if (it.isCard) it.json else null })
            out.write(",\"removedSets\":")
            out.array(page.filter { !it.isCard && it.json == null }.map { json.writeValueAsString(it.id) })
            out.write(",\"removedCards\":")
            out.array(page.filter { it.isCard && it.json == null }.map { json.writeValueAsString(it.id) })
            out.write("}")
        }
    }

    /** The first rows after [from] that had changed by [head]; one more than asked for, to know whether there is more. */
    private fun <T : Any> rows(
        select: String, asked: Asked, head: Long, withRemoved: Boolean, from: Position, afterId: String, map: (java.sql.ResultSet) -> T,
    ): List<T> {
        val (inLanguages, languageArgs) = db.inLanguages(asked.languages)
        val removed = if (withRemoved) "" else " AND removed = FALSE"
        val args = listOf<Any>(from.revision, head, from.revision, afterId) + languageArgs + (asked.limit + 1)
        return db.jdbc.query(
            "$select WHERE rev >= ? AND rev <= ? AND (rev > ? OR id > ?)$inLanguages$removed ORDER BY rev, id LIMIT ?",
            { rs, _ -> map(rs) },
            *args.toTypedArray(),
        )
    }

    @GetMapping("/sets")
    fun sets(@RequestParam language: List<String>?, request: HttpServletRequest, response: HttpServletResponse) {
        val languages = languages(language)
        val (inLanguages, args) = db.inLanguages(languages)
        val state = db.jdbc.query(
            "SELECT COALESCE(MAX(rev), 0), COUNT(*), COALESCE(MAX(updated_at), 0) FROM card_set WHERE 1 = 1$inLanguages",
            { rs, _ -> "${rs.getLong(1)}.${rs.getLong(2)}.${rs.getLong(3)}" },
            *args.toTypedArray(),
        ).single()
        if (alreadyHas(request, response, weakEtag(languages.joinToString(","), state), caching)) return

        val sets = db.jdbc.query(
            "SELECT id, body FROM card_set WHERE removed = FALSE$inLanguages",
            { rs, _ ->
                val body = rs.getString(2)
                Triple(rs.getString(1), json.readTree(body).get("releaseDate")?.asString().orEmpty(), body)
            },
            *args.toTypedArray(),
        ).sortedWith(compareByDescending<Triple<String, String, String>> { it.second }.thenBy { it.first })
        response.writeText { out ->
            out.write("{\"sets\":")
            out.array(sets.map { it.third })
            out.write("}")
        }
    }

    @GetMapping("/sets/{language}/{set}")
    fun set(@PathVariable language: String, @PathVariable set: String, request: HttpServletRequest, response: HttpServletResponse) {
        val id = id(language, set, "set")
        val (body, setState) = db.jdbc.query(
            "SELECT body, rev, updated_at FROM card_set WHERE id = ? AND removed = FALSE",
            { rs, _ -> rs.getString(1) to "${rs.getLong(2)}.${rs.getLong(3)}" },
            id,
        ).firstOrNull() ?: throw notFound("There is no such set")
        // With removed cards too. The count catches a card that has been moved to another set.
        val cardState = db.jdbc.query(
            "SELECT COALESCE(MAX(rev), 0), COUNT(*), COALESCE(MAX(updated_at), 0) FROM card WHERE set_id = ?",
            { rs, _ -> "${rs.getLong(1)}.${rs.getLong(2)}.${rs.getLong(3)}" },
            id,
        ).single()
        if (alreadyHas(request, response, weakEtag(id, setState, cardState), caching)) return

        val cards = db.jdbc.query(
            "SELECT body, small_image, large_image FROM card WHERE set_id = ? AND removed = FALSE ORDER BY position, id",
            { rs, _ -> cardJson(rs.getString(1), rs.getString(2), rs.getString(3)) },
            id,
        )
        response.writeText { out ->
            out.write("{\"set\":$body,\"cards\":")
            out.array(cards)
            out.write("}")
        }
    }

    @GetMapping("/cards/{language}/{card}")
    fun card(@PathVariable language: String, @PathVariable card: String, response: HttpServletResponse) {
        val found = db.jdbc.query(
            "SELECT body, small_image, large_image, details FROM card WHERE id = ? AND removed = FALSE",
            { rs, _ -> cardJson(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)) },
            id(language, card, "card"),
        ).firstOrNull() ?: throw notFound("There is no such card")
        response.writeText { it.write(found) }
    }

    @PostMapping("/cards/lookup")
    fun lookUp(@RequestBody body: CardIds, response: HttpServletResponse) {
        val cards = db.jdbc.query(
            "SELECT body, small_image, large_image FROM card WHERE id ${db.among} AND removed = FALSE",
            { rs, _ -> cardJson(rs.getString(1), rs.getString(2), rs.getString(3)) },
            db.list(body.checked()),
        )
        response.writeText { out ->
            out.write("{\"cards\":")
            out.array(cards)
            out.write("}")
        }
    }
}

/** The id from the two parts of an address. */
fun id(language: String, part: String, what: String): String =
    "$language/$part".also { if (!isLanguage(language) || !isId(it)) throw notFound("There is no such $what") }
