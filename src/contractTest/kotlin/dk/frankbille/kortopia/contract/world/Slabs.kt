package dk.frankbille.kortopia.contract.world

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client

/** Invented prices for graded copies, from an invented source in another currency than the ordinary ones. */
object Slabs {

    val PSA_9 = mapOf("company" to "psa", "grade" to "9", "number" to "00000001")
    val PSA_10 = mapOf("company" to "psa", "grade" to "10")
    val CGC_PRISTINE = mapOf("company" to "cgc", "grade" to "pristine-10")

    const val LIST = "/ingest/graded-cards"
    const val PRICES = "/portfolio/graded-prices"
    const val VALUES = "/portfolio/values?graded=true"

    fun address(
        day: String,
        source: String = "slabsales",
        currency: String = "USD",
    ): String =
        "/ingest/graded-prices?source=$source&currency=$currency&day=$day"

    fun price(
        card: String,
        grading: Map<String, String>,
        market: Int? = null,
        low: Int? = null,
        version: String = "normal",
    ): Map<String, Any> =
        buildMap {
            put("card", card)
            put("version", version)
            put("company", grading.getValue("company"))
            put("grade", grading.getValue("grade"))
            market?.let { put("market", it) }
            low?.let { put("low", it) }
        }

    fun deliver(
        deliverer: Client,
        day: String,
        vararg lines: Any,
    ): Answer =
        deliverer.deliver(address(day), lines.toList()).expect(200)
}
