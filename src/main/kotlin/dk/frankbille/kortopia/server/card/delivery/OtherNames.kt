package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.delivery.checkText
import dk.frankbille.kortopia.server.delivery.isWholeText
import dk.frankbille.kortopia.server.delivery.requireInLine
import java.util.TreeMap

private const val MOST_NAMES = 30
private const val LONGEST_NAME = 200

/** Names in other languages, in the order of the languages, so that the order they were sent in is no change. */
fun checkOtherNames(names: Map<String, String?>?): Map<String, String>? {
    if (names.isNullOrEmpty()) {
        return null
    }
    requireInLine(names.size <= MOST_NAMES) { "'names' may have at most 30 names" }
    val sortedNames = TreeMap<String, String>()
    for ((language, name) in names) {
        requireInLine(name != null && isWholeText(language)) { "'names' has a name that isn't text" }
        checkText("names", name, LONGEST_NAME)
        sortedNames[language] = name
    }
    return sortedNames
}
