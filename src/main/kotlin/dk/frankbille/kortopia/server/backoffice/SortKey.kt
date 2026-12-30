package dk.frankbille.kortopia.server.backoffice

/** What a table of [CardGroup] can be ordered by. */
enum class SortKey(
    val title: String,
    val isNumber: Boolean,
    val beginsHigh: Boolean,
) {
    NAME("Name", false, false),
    RELEASED("Released", true, true),
    CARDS("Cards", true, true),

    // The least complete is what one looks for.
    PRINTED("Of the printed", true, false),
    PICTURES("With a picture", true, false),
    PRICES("With a price", true, false),
    FINGERPRINTS("With a fingerprint", true, false),
}
