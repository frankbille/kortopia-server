package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.card.joinCatalogId
import dk.frankbille.kortopia.server.cardindex.plainText
import dk.frankbille.kortopia.server.cardindex.withoutLeadingZeros
import dk.frankbille.kortopia.server.web.notFound
import java.sql.ResultSet

// What the backoffice and the portfolio still use, until they are written again.

fun ResultSet.amount(column: Int): Long? = getLong(column).takeUnless { wasNull() }

fun dayText(epochDay: Long): String = java.time.LocalDate.ofEpochDay(epochDay).toString()

fun id(language: String, part: String, what: String): String =
    joinCatalogId(language, part) ?: throw notFound("There is no such $what")

private fun forLike(text: String) = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

/** What was typed, made ready to look for in `card_index`. */
class Wanted(typed: String) {
    private val all = plainText(typed.take(100))

    /** More words than this say nothing more. */
    private val words = all.split(' ').filter { it.isNotEmpty() }.take(8)
    val isEmpty get() = words.isEmpty()

    /**
     * Every word must be there: anywhere in a name, as a whole number, or as the beginning of an id with or without its language.
     * For `card_index` as `i`, with [arguments].
     */
    val condition = words.joinToString(" AND ") { "(i.names LIKE ? ESCAPE '\\' OR i.keys LIKE ? ESCAPE '\\' OR i.keys LIKE ? ESCAPE '\\')" }
    val arguments: List<Any> = words.flatMap { listOf("%${forLike(it)}%", "% ${forLike(withoutLeadingZeros(it))} %", "%\n${forLike(it)}%") }

    /** For `i.names`: a card that is called exactly this. */
    val exactly = "%\n${forLike(all)}\n%"

    fun isIn(vararg texts: String?) = !isEmpty && texts.any { it != null && all in plainText(it) }
}
