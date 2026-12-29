package dk.frankbille.kortopia.server.portfolio.copy

import dk.frankbille.kortopia.server.exceptions.InvalidInputException

// What a phone sends. Every field may be missing in the inputs, although the contract says otherwise: one bad change in a
// queue must be refused by itself, not make the whole request fail again and again. So they are checked here.

private val UUID_PATTERN = Regex("[0-9A-Fa-f]{8}(-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}")
private val CARD_ID_PATTERN = Regex("""[a-z]{2,3}(-[a-z0-9]{2,8})*/[^/\s\p{Z}\x{FEFF}]{1,100}""")

private const val YEAR_3000 = 32_503_680_000_000L
private const val LONGEST_VERSION = 100
private const val LONGEST_CARD_ID = 120
private const val LONGEST_NAME = 200
private const val LONGEST_NUMBER = 40
private const val LONGEST_SET_ID = 120
private const val LONGEST_SET_NAME = 200
private const val LONGEST_IMAGE = 500
private const val MOST_VERSIONS = 100
private const val LARGEST_CARD = 2000

/** What each version takes in the JSON besides its own characters. */
private const val AROUND_A_VERSION = 3

private val SURROGATES = 0xD800..0xDFFF

/** In lower case, or null when it isn't a UUID. */
fun findUuid(value: String?): String? =
    value
        ?.takeIf(UUID_PATTERN::matches)
        ?.lowercase()

fun checkUuid(
    value: String?,
    name: String,
): String = findUuid(value) ?: throw InvalidInputException("$name must be a UUID")

/** Also refuses what PostgreSQL can't store: the character 0, and half of a pair of characters. */
fun checkText(
    value: String?,
    name: String,
    longest: Int,
): String {
    if (value == null) {
        throw InvalidInputException("$name is missing")
    }
    if (value.codePointCount(0, value.length) > longest) {
        throw InvalidInputException("$name has at most $longest characters")
    }
    if (value.codePoints().anyMatch { it == 0 || it in SURROGATES }) {
        throw InvalidInputException("$name has a character that can't be saved")
    }
    return value
}

fun checkTime(
    value: Long?,
    name: String,
): Long {
    if (value == null || value <= 0 || value >= YEAR_3000) {
        throw InvalidInputException("$name must be a time in milliseconds")
    }
    return value
}

fun checkVersion(value: String?): String = checkText(value, "version", LONGEST_VERSION)

/** Null when it isn't set, which is sent as empty text. */
fun checkCondition(value: String): CardCondition? {
    if (value.isEmpty()) {
        return null
    }
    return CardCondition.find(value) ?: throw InvalidInputException(
        "condition must be empty or one of ${CardCondition.entries.joinToString { it.code }}",
    )
}

fun checkCard(input: SavedCardInput?): SavedCard {
    if (input == null) {
        throw InvalidInputException("card is missing")
    }
    val id = checkText(input.id, "card.id", LONGEST_CARD_ID)
    if (!CARD_ID_PATTERN.matches(id)) {
        throw InvalidInputException("card.id isn't the id of a card")
    }
    val versions = input.versions ?: throw InvalidInputException("card.versions is missing")
    if (versions.size > MOST_VERSIONS) {
        throw InvalidInputException("card.versions has at most $MOST_VERSIONS versions")
    }
    val card =
        SavedCard(
            id = id,
            name = checkText(input.name, "card.name", LONGEST_NAME),
            number = checkText(input.number, "card.number", LONGEST_NUMBER),
            setID = checkText(input.setID, "card.setID", LONGEST_SET_ID),
            setName = checkText(input.setName, "card.setName", LONGEST_SET_NAME),
            image = input.image?.let { checkText(it, "card.image", LONGEST_IMAGE) },
            versions = versions.map(::checkVersion),
        )
    // It is saved with every copy of the card.
    val size = card.name.length + card.setName.length + card.versions.sumOf { it.length + AROUND_A_VERSION }
    if (size > LARGEST_CARD) {
        throw InvalidInputException("card is too large")
    }
    return card
}
