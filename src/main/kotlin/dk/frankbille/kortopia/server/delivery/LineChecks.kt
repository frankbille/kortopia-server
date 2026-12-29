package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.card.isCatalogId
import tools.jackson.databind.node.ObjectNode

private const val LONGEST_VERSION = 100
private val HALVES_OF_CHARACTERS = 0xD800..0xDFFF

/** Text that the database keeps as it is: a lone half of a character would be stored as something else. */
fun isWholeText(text: String): Boolean = text.codePoints().noneMatch { it in HALVES_OF_CHARACTERS }

/** [value] if it has the right length, or null when it is left out. */
fun checkText(
    field: String,
    value: String?,
    longest: Int,
    shortest: Int = 0,
): String? {
    if (value == null) {
        return null
    }
    requireInLine(value.codePointCount(0, value.length) in shortest..longest && isWholeText(value)) {
        if (shortest > 0) {
            "'$field' must have from $shortest to $longest characters"
        } else {
            "'$field' may have at most $longest characters"
        }
    }
    return value
}

/** A field that is empty is the same as one that is left out. */
fun checkOptionalText(
    field: String,
    value: String?,
    longest: Int,
): String? = checkText(field, value, longest)?.ifEmpty { null }

/** A version is part of a price's key, so it can't have characters that a database refuses. */
fun checkVersion(version: String): String {
    val isRightLength = version.codePointCount(0, version.length) <= LONGEST_VERSION
    requireInLine(isRightLength && isWholeText(version) && version.none { it.isISOControl() }) {
        "A version may have at most 100 characters"
    }
    return version
}

fun checkCatalogId(id: String?): String {
    requireInLine(id != null && isCatalogId(id)) { "An id is a language, a slash and the source's id, without spaces" }
    return id
}

/** The id in a field, if it can be one, for the list of refused lines. */
fun ObjectNode.findCatalogId(field: String): String? = findText(field)?.takeIf(::isCatalogId)
