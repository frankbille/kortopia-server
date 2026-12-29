package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Choice

data class PriceOverviewPage(
    /** Days that are still being worked out. */
    val left: Long,
    val choices: SourceChoices,
    val newest: List<NewestRow>,
    /** Changes on the newest day that look like faults. */
    val faults: Long,
    val reaches: List<Choice>,
    val value: ValueHistory?,
    val priceless: List<PricelessRow>,
)
