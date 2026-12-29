package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.session.BACKOFFICE
import jakarta.servlet.http.HttpServletRequest
import java.net.URLEncoder
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable

/**
 * A long list, shown a page at a time, with `backoffice/pager.html` below it. A page asks the database how many there are, makes this, and then asks for
 * `LIMIT` [size] `OFFSET` [offset].
 *
 * @param asked the `page` in the address, whatever it is: what isn't a page of the list becomes the nearest that is, or the first
 * @param path where the list is, and [query] what else was asked for, which the links to the other pages keep
 */
class Paging(asked: String?, val total: Long, val size: Int = 50, path: String, private val query: Map<String, Array<String>> = emptyMap()) {
    val pages: Long = if (total <= 0) 1 else (total - 1) / size + 1
    val page: Long = (asked?.toLongOrNull() ?: 1).coerceIn(1, pages)
    val offset: Long = (page - 1) * size

    /** Never to another site, whatever was asked for. */
    private val path = if (path == BACKOFFICE || path.startsWith("$BACKOFFICE/")) path else BACKOFFICE

    val previous: String? get() = if (page > 1) address(page - 1) else null
    val next: String? get() = if (page < pages) address(page + 1) else null

    fun toPageable(): Pageable = PageRequest.of((page - 1).toInt(), size)

    private fun address(number: Long): String {
        val kept = query.filterKeys { it != "page" && it != "_csrf" }.flatMap { (name, values) -> values.map { name to it } }
        return path + "?" + (kept + ("page" to number.toString())).joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
    }

    private fun encode(text: String) = URLEncoder.encode(text, Charsets.UTF_8)

    companion object {
        fun of(request: HttpServletRequest, total: Long, size: Int = 50) =
            Paging(request.getParameter("page"), total, size, request.requestURI, request.parameterMap)
    }
}
