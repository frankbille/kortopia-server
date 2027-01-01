package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.card.imageVersionOf
import dk.frankbille.kortopia.server.session.BACKOFFICE
import org.springframework.web.util.UriUtils
import java.net.URLEncoder

/**
 * The addresses of the pages, on the pages as `to`. An id can have nearly any character in it, so it is never put into
 * an address in another way.
 */
object PageAddresses {

    const val CARDS = "$BACKOFFICE/cards"
    const val CORRECTIONS = "$BACKOFFICE/corrections"
    const val MISSING = "$BACKOFFICE/missing"
    const val MISSING_GRADED = "$MISSING/graded"
    const val PRICES = "$BACKOFFICE/prices"
    const val SCANS = "$BACKOFFICE/scans"
    const val USERS = "$BACKOFFICE/users"
    const val KEYS = "$BACKOFFICE/keys"
    const val DELIVERIES = "$BACKOFFICE/deliveries"
    const val MAINTENANCE = "$BACKOFFICE/maintenance"

    /** The page of a user, or what can be done there. */
    @JvmOverloads
    fun user(
        userId: String,
        action: String = "",
    ): String = buildInside(USERS, userId, action)

    /** Where it is asked whether to move the portfolio of a user to another. */
    fun movePortfolio(
        fromUserId: String,
        toUserId: String,
    ): String = page(user(fromUserId, "move"), QueryParameter("to", toUserId))

    fun key(
        syncKeyId: String,
        action: String,
    ): String = buildInside(KEYS, syncKeyId, action)

    fun delivery(deliveryId: String): String = buildInside(DELIVERIES, deliveryId, "")

    fun language(language: String): String = "$CARDS/$language"

    fun series(
        language: String,
        series: String,
    ): String = page(language(language), QueryParameter("series", series))

    fun set(setId: String): String = buildBelow(setId, "set")

    fun card(cardId: String): String = buildBelow(cardId, "card")

    /** Where the corrections of a card are saved. */
    fun cardCorrections(cardId: String): String = "${card(cardId)}/corrections"

    /** Where one correction of a card is taken back. */
    fun cardCorrectionTakeBack(cardId: String): String = "${card(cardId)}/corrections/take-back"

    /** A list of what is missing, as in `Kind` and `Show`. */
    fun missing(
        kind: String,
        show: String?,
        language: String?,
    ): String = page("$MISSING/$kind", QueryParameter("show", show), QueryParameter("language", language))

    /**
     * A page about prices, which begins with `/` but for the first.
     *
     * @param origin the key of an `Origin`
     */
    fun prices(
        path: String,
        origin: String?,
        language: String?,
        vararg more: QueryParameter,
    ): String = page(PRICES + path, QueryParameter("from", origin), QueryParameter("language", language), *more)

    /** With the version, so that the browser can keep it. */
    fun picture(
        cardId: String,
        size: String,
        sha256: String,
    ): String = "${card(cardId)}/$size?v=${imageVersionOf(sha256)}"

    /** [path] with what is asked for. What is empty is left out. */
    fun page(
        path: String,
        vararg query: QueryParameter,
    ): String {
        val asked =
            query
                .filter { it.value != null }
                .joinToString("&") { "${it.name}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" }
        return if (asked.isEmpty()) path else "$path?$asked"
    }

    private fun buildInside(
        path: String,
        id: String,
        action: String,
    ): String {
        val below = if (action.isEmpty()) "" else "/$action"
        return "$path/${encodeSegment(id)}$below"
    }

    /** An id begins with the language: `en/moss1`. */
    private fun buildBelow(
        id: String,
        kind: String,
    ): String = "$CARDS/${id.substringBefore('/')}/$kind/${encodeSegment(id.substringAfter('/'))}"

    private fun encodeSegment(text: String): String = UriUtils.encodePathSegment(text, Charsets.UTF_8)
}
