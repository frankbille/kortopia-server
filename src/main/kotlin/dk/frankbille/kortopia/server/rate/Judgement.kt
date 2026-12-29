package dk.frankbille.kortopia.server.rate

/**
 * @param newDays the days to save
 * @param refusals why the others weren't believed
 */
data class Judgement(
    val newDays: List<DailyRates>,
    val refusals: List<String>,
)
