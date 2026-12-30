package dk.frankbille.kortopia.server.backoffice

/** What [CatalogStatisticsRepository] counts of the cards of one set. */
data class SetCardCounts(
    val setId: String,
    val cards: Long,
    val pictures: Long,
    val prices: Long,
    val lost: Long,
    /** Cards with a number that is a plain one. */
    val plainNumbers: Long,
    /** The numbers up to the printed size that a card has. */
    val found: Long,
    /** Cards with one of the newest method. */
    val fingerprints: Long,
)
