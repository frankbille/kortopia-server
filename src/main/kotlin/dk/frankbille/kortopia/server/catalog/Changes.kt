package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.invalid

/** What `/changes/cards` and `/changes/prices` share. */
data class Asked(val languages: List<String>, val limit: Int, val scope: String)

fun asked(feed: String, language: List<String>?, limit: Int?): Asked {
    val languages = languages(language)
    val most = limit ?: 5000
    if (most !in 1..10_000) throw invalid("limit must be from 1 to 10000")
    return Asked(languages, most, "$feed:${languages.joinToString(",")}")
}

/** A condition that keeps to the [languages], if any were asked for, and its argument. */
fun Database.inLanguages(languages: List<String>): Pair<String, List<Any>> =
    if (languages.isEmpty()) "" to emptyList() else " AND language $among" to listOf(list(languages))
