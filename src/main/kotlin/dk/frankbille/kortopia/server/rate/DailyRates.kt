package dk.frankbille.kortopia.server.rate

import java.math.BigDecimal
import java.time.LocalDate
import java.util.SortedMap

/** How much of each currency one euro is worth on [day]. The euro itself is among them. */
data class DailyRates(
    val day: LocalDate,
    val rates: SortedMap<String, BigDecimal>,
)
