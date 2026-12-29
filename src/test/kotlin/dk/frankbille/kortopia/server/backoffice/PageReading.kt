package dk.frankbille.kortopia.server.backoffice

import org.springframework.web.util.HtmlUtils

private fun Page.ids(kind: String) =
    links
        .mapNotNull { link ->
            Regex("^/backoffice/cards/([^/]+)/$kind/([^/?]+)$").find(link)?.destructured?.let { (language, id) ->
                "$language/$id"
            }
        }.distinct()

/** The ids of the cards that are linked to, as they are in the address, in the order of the page. */
internal val Page.cardIds get() = ids("card")

/** The same for sets. */
internal val Page.setIds get() = ids("set")

/** The only row with a cell that begins with [cell]. */
internal fun Page.row(cell: String): List<String> = rows.single { row -> row.any { it.startsWith(cell) } }

internal val Page.pictures: List<String> get() =
    Regex("<img[^>]*src=\"([^\"]*)\"")
        .findAll(html)
        .map {
            HtmlUtils.htmlUnescape(it.groupValues[1])
        }.toList()
