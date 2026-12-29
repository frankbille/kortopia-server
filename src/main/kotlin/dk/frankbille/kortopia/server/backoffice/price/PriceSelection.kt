package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Origin
import dk.frankbille.kortopia.server.backoffice.PriceDays

/**
 * What every page about prices can be asked for: the source, and the language. What isn't there becomes the first
 * source, or all languages.
 */
data class PriceSelection(
    val origins: List<Origin>,
    val origin: Origin?,
    val language: String?,
    /** All languages that the source has. */
    val languages: List<String>,
    /** Of the source and the language. */
    val days: PriceDays?,
)
