package dk.frankbille.kortopia.server.backoffice.price

data class PriceDaysPage(
    val left: Long,
    val choices: SourceChoices,
    /** Null when there are no prices. */
    val shown: YearOfDays?,
)
