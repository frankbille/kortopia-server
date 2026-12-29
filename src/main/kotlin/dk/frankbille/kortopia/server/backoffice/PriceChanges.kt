package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.pricestatistics.JumpRule
import dk.frankbille.kortopia.server.catalog.amount
import dk.frankbille.kortopia.server.db.Database
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet

/** One version of a card, as it is named in a list. */
data class PricedCard(val id: String, val name: String, val number: String, val setName: String, val version: String) {
    val address get() = PageAddresses.card(id)
    val language get() = id.substringBefore('/')
}

data class Move(val card: PricedCard, val before: Long, val now: Long) {
    val change get() = now - before
}

/** A price that looks like a fault. [came] is the day it came back, and [back] says that it is itself the way back from an earlier one. */
data class Jump(
    val card: PricedCard, val origin: Origin, val dayBefore: Long, val before: Long, val offerBefore: Boolean, val day: Long, val after: Long, val offer: Boolean,
    val now: Long?, val came: Long?, val back: Boolean,
) {
    val rose get() = after > before
}

/** Which cards changed the most, and which changes look like faults. */
@Component
class PriceChanges(private val db: Database, private val json: ObjectMapper) {
    private val jdbc = db.jdbc

    /**
     * The usual prices of the days [before] and [day] side by side, of all cards that have one on both. The lowest offer isn't used, as it is what one person asks.
     *
     * @param atLeast the higher of the two, in hundredths
     */
    fun moves(origin: Origin, language: String?, before: Long, day: Long, rises: Boolean, inPercent: Boolean, atLeast: Long, limit: Int): List<Move> {
        val higher = if (rises) "p" else "b"
        val lower = if (rises) "b" else "p"
        // From nothing, no percent can be said: those come first.
        val order = if (inPercent) (if (rises) "CAST(p.market AS DOUBLE PRECISION) / CASE WHEN b.market = 0 THEN 0.01 ELSE b.market END DESC" else "CAST(p.market AS DOUBLE PRECISION) / b.market") else "$higher.market - $lower.market DESC"
        val arguments = listOfNotNull<Any>(before, day, origin.source, origin.currency, atLeast, language, limit)
        return jdbc.query(
            """SELECT $NAMES, m.amount_before, m.amount FROM (
                   SELECT s.id, s.card_id, s.version, b.market AS amount_before, p.market AS amount, ROW_NUMBER() OVER (ORDER BY $order, $higher.market DESC, s.id) AS place
                   FROM price_point b JOIN price_point p ON p.series_id = b.series_id AND b.day = ? AND p.day = ?
                   JOIN price_series s ON s.id = p.series_id JOIN card c ON c.id = s.card_id
                   WHERE s.source = ? AND s.currency = ? AND $higher.market > $lower.market AND $higher.market >= ? AND c.removed = FALSE ${if (language == null) "" else "AND s.language = ?"}
               ) m JOIN card c ON c.id = m.card_id JOIN card_set t ON t.id = c.set_id WHERE m.place <= ? ORDER BY m.place""",
            { rs, _ -> Move(card(rs), rs.getLong("amount_before"), rs.getLong("amount")) }, *arguments.toTypedArray(),
        )
    }

    fun countJumps(language: String?, from: Long): Long =
        jdbc.queryForObject<Long>("SELECT COUNT(*) FROM price_jump j JOIN price_series s ON s.id = j.series_id WHERE j.day >= ? ${inLanguage(language)}", *listOfNotNull<Any>(from, language).toTypedArray())!!

    /** From the day [from], newest first. */
    fun jumps(language: String?, from: Long, limit: Int, offset: Long): List<Jump> = jdbc.query(
        """SELECT m.*, $NAMES, (SELECT x.amount_before FROM price_jump x WHERE x.series_id = m.id AND x.day < m.day ORDER BY x.day DESC LIMIT 1) AS earlier,
                  (SELECT x.day FROM price_jump x WHERE x.series_id = m.id AND x.day > m.day ORDER BY x.day LIMIT 1) AS later,
                  (SELECT x.amount FROM price_jump x WHERE x.series_id = m.id AND x.day > m.day ORDER BY x.day LIMIT 1) AS amount_later
           FROM (SELECT j.*, s.id, s.card_id, s.version, s.source, s.currency, COALESCE(s.market, s.low) AS latest, CASE WHEN j.amount > j.amount_before THEN j.amount ELSE j.amount_before END AS higher
                 FROM price_jump j JOIN price_series s ON s.id = j.series_id WHERE j.day >= ? ${inLanguage(language)} ORDER BY j.day DESC, higher DESC, s.id LIMIT ? OFFSET ?) m
           JOIN card c ON c.id = m.card_id JOIN card_set t ON t.id = c.set_id ORDER BY m.day DESC, m.higher DESC, m.id""",
        { rs, _ ->
            fun orNull(column: String) = rs.getLong(column).takeUnless { rs.wasNull() }
            val before = rs.getLong("amount_before")
            val after = rs.getLong("amount")
            Jump(
                card(rs), Origin(rs.getString("source"), rs.getString("currency")), rs.getLong("day_before"), before, rs.getBoolean("offer_before"), rs.getLong("day"), after,
                rs.getBoolean("offer"), orNull("latest"), orNull("later")?.takeUnless { JumpRule.isJump(before, rs.getLong("amount_later")) },
                orNull("earlier")?.let { !JumpRule.isJump(it, after) } ?: false,
            )
        },
        *listOfNotNull<Any>(from, language, limit, offset).toTypedArray(),
    )

    private fun inLanguage(language: String?) = if (language == null) "" else "AND s.language = ?"

    private fun card(rs: ResultSet): PricedCard {
        val card = json.readTree(rs.getString("card_body"))
        return PricedCard(
            rs.getString("card_id"), card.get("name")?.asString().orEmpty(), card.get("number")?.asString().orEmpty(),
            json.readTree(rs.getString("set_body")).get("name")?.asString().orEmpty(), rs.getString("version"),
        )
    }

    /** All days of a card's prices from the day [from], by version. */
    fun ofCard(card: String, from: Long): Map<Triple<String, String, String>, List<PricePoint>> {
        val found = LinkedHashMap<Triple<String, String, String>, MutableList<PricePoint>>()
        jdbc.query(
            """SELECT s.version, s.source, s.currency, p.day, p.market, p.low FROM price_series s JOIN price_point p ON p.series_id = s.id
               WHERE s.card_id = ? AND p.day >= ? ORDER BY s.version, s.source, s.currency, p.day""",
            { rs ->
                found.getOrPut(Triple(rs.getString(1), rs.getString(2), rs.getString(3))) { ArrayList() }.add(PricePoint(rs.getLong(4), rs.amount(5), rs.amount(6)))
            },
            card, from,
        )
        return found
    }

    private companion object {
        /** For what is found as `m`, its card as `c` and the set as `t`. */
        const val NAMES = "m.card_id, m.version, c.body AS card_body, t.body AS set_body"
    }
}

data class PricePoint(val day: Long, val market: Long?, val low: Long?)
