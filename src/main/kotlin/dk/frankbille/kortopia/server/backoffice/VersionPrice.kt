package dk.frankbille.kortopia.server.backoffice

/** What one version of a card costs, in each currency. Without [prices] nobody knows. */
data class VersionPrice(
    val version: String,
    val prices: List<PriceNow>,
) {

    val isPriceless
        get() = prices.all { it.text == null }
}
