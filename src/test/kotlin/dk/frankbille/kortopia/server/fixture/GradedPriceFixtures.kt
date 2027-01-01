package dk.frankbille.kortopia.server.fixture

import dk.frankbille.kortopia.server.Client

// Everything here is made up.

fun gradedPrice(
    card: String,
    market: Long?,
    company: String = "psa",
    grade: String = "9",
    version: String = "normal",
    low: Long? = null,
): Map<String, Any?> = price(card, market, version, low) + mapOf("company" to company, "grade" to grade)

fun Client.gradedPrices(
    day: String,
    vararg lines: Any,
    source: String = "slabsales",
    currency: String = "USD",
) = deliver("/ingest/graded-prices?source=$source&currency=$currency&day=$day", lines.toList()).saved()
