package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.web.invalid
import java.util.UUID

// What a phone sends. Every field may be missing here, although the contract says otherwise: one bad change in a queue must be
// refused by itself, not make the whole request fail again and again.

data class PortfolioSync(val cursor: String?, val limit: Int?, val changes: List<SentChange?>)

data class SentChange(
    val id: String?, val type: String?, val copy: String?, val card: SentCard?, val version: String?, val condition: String?, val at: Long?,
)

data class PortfolioImport(val entries: List<SentEntry?>)

data class SentEntry(val id: String?, val card: SentCard?, val version: String?, val quantity: Int?, val addedAt: Long?)

data class SentCard(
    val id: String?, val name: String?, val number: String?, val setID: String?, val setName: String?, val image: String?, val versions: List<String?>?,
)

/** The app's own copy of what identifies a card. */
data class SavedCard(
    val id: String, val name: String, val number: String, val setID: String, val setName: String, val image: String?, val versions: List<String>,
)

fun uuid(value: String?, name: String): String {
    if (value == null || !UUID.matches(value)) throw invalid("$name must be a UUID")
    return value.lowercase()
}

/** Also refuses what PostgreSQL can't store: the character 0, and half of a pair of characters. */
fun text(value: String?, name: String, longest: Int): String {
    if (value == null) throw invalid("$name is missing")
    if (value.codePointCount(0, value.length) > longest) throw invalid("$name has at most $longest characters")
    if (value.codePoints().anyMatch { it == 0 || it in 0xD800..0xDFFF }) throw invalid("$name has a character that can't be saved")
    return value
}

fun time(value: Long?, name: String): Long {
    if (value == null || value <= 0 || value >= YEAR_3000) throw invalid("$name must be a time in milliseconds")
    return value
}

fun version(value: String?) = text(value, "version", 100)

fun card(sent: SentCard?): SavedCard {
    if (sent == null) throw invalid("card is missing")
    val id = text(sent.id, "card.id", 120)
    if (!CARD_ID.matches(id)) throw invalid("card.id isn't the id of a card")
    val versions = sent.versions ?: throw invalid("card.versions is missing")
    if (versions.size > 100) throw invalid("card.versions has at most 100 versions")
    val card = SavedCard(
        id, text(sent.name, "card.name", 200), text(sent.number, "card.number", 40), text(sent.setID, "card.setID", 120),
        text(sent.setName, "card.setName", 200), sent.image?.let { text(it, "card.image", 500) }, versions.map(::version),
    )
    // It is saved with every copy of the card.
    if (card.name.length + card.setName.length + card.versions.sumOf { it.length + 3 } > 2000) throw invalid("card is too large")
    return card
}

private val UUID = Regex("[0-9A-Fa-f]{8}(-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}")
private val CARD_ID = Regex("""[a-z]{2,3}(-[a-z0-9]{2,8})*/[^/\s\p{Z}\x{FEFF}]{1,100}""")
private const val YEAR_3000 = 32_503_680_000_000L
