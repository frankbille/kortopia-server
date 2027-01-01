package dk.frankbille.kortopia.server.feed

/** Each has numbers of its own. The names in small letters are in the database, and in the cursors that phones have. */
enum class FeedName {
    CARDS,
    PRICES,
    FINGERPRINTS,
    GRADED_PRICES,
    ;

    val id: String = name.lowercase()
}
