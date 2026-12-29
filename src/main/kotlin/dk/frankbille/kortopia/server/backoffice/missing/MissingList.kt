package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.Lack

/** The lists. The keys are in the address. */
enum class MissingList(
    val key: String,
    val title: String,
    val lack: Lack?,
) {
    PICTURES("pictures", "Cards without a picture", Lack.PICTURES),
    PRICES("prices", "Cards without a price", Lack.PRICES),
    EMPTY_SETS("sets", "Sets without cards", null),
    REMOVED("removed", "Removed cards", null),
}
