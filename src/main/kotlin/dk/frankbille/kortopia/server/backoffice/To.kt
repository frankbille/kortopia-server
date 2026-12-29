package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.card.imageVersionOf
import dk.frankbille.kortopia.server.session.BACKOFFICE
import org.springframework.web.util.UriUtils
import java.net.URLEncoder

/** The addresses of the pages, on the pages as `to`. An id can have nearly any character in it, so it is never put into an address in another way. */
object To {
    const val CARDS = "$BACKOFFICE/cards"
    const val MISSING = "$BACKOFFICE/missing"
    const val PRICES = "$BACKOFFICE/prices"
    const val USERS = "$BACKOFFICE/users"
    const val KEYS = "$BACKOFFICE/keys"
    const val DELIVERIES = "$BACKOFFICE/deliveries"
    const val MAINTENANCE = "$BACKOFFICE/maintenance"

    /** The page of a user, or what can be done there. */
    @JvmOverloads
    fun user(id: String, action: String = ""): String = inside(USERS, id, action)

    fun key(id: String, action: String): String = inside(KEYS, id, action)

    fun delivery(id: String): String = inside(DELIVERIES, id, "")

    fun language(language: String): String = "$CARDS/$language"

    fun series(language: String, series: String): String = page(language(language), "series" to series)

    fun set(id: String): String = below(id, "set")

    fun card(id: String): String = below(id, "card")

    /** A list of what is missing, as in `Kind` and `Show`. */
    fun missing(kind: String, show: String?, language: String?): String = page("$MISSING/$kind", "show" to show, "language" to language)

    /** A page about prices, which begins with `/` but for the first. [origin] is the key of an `Origin`. */
    fun prices(path: String, origin: String?, language: String?, vararg more: Pair<String, String?>): String = page(PRICES + path, "from" to origin, "language" to language, *more)

    /** With the version, so that the browser can keep it. */
    fun picture(card: String, size: String, sha256: String): String = "${card(card)}/$size?v=${imageVersionOf(sha256)}"

    /** [path] with what is asked for. What is empty is left out. */
    fun page(path: String, vararg query: Pair<String, String?>): String {
        val asked = query.filter { it.second != null }.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, Charsets.UTF_8)}" }
        return if (asked.isEmpty()) path else "$path?$asked"
    }

    private fun inside(path: String, id: String, action: String) = "$path/${UriUtils.encodePathSegment(id, Charsets.UTF_8)}" + if (action.isEmpty()) "" else "/$action"

    private fun below(id: String, kind: String) = "$CARDS/${id.substringBefore('/')}/$kind/${UriUtils.encodePathSegment(id.substringAfter('/'), Charsets.UTF_8)}"
}
