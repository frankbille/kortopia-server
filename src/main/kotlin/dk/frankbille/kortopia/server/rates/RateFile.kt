package dk.frankbille.kortopia.server.rates

import java.io.InputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.SortedMap
import java.util.TreeMap
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

/** How much of each currency one euro is worth on [day]. The euro itself is among them. */
data class RateDay(val day: LocalDate, val rates: SortedMap<String, BigDecimal>)

class StrangeRates(why: String) : Exception(why)

/**
 * Reads the European Central Bank's file: a `Cube` for each day, with a `Cube` for each currency.
 *
 * A rate that can't be read is left out, and [judge] then sees that it is missing. Without knowing the day, nothing in the file can be used.
 */
object RateFile {
    private val CURRENCY = Regex("[A-Z]{3}")
    private val RATE = Regex("[0-9]{1,9}(\\.[0-9]{1,9})?")
    private val xml = XMLInputFactory.newDefaultFactory().apply {
        // A file from outside must not be able to make the server read other files or addresses.
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
    }

    /** The days in order, the oldest first. */
    fun read(file: InputStream): List<RateDay> {
        val days = TreeMap<LocalDate, RateDay>()
        try {
            val reader = xml.createXMLStreamReader(file)
            var rates: MutableMap<String, BigDecimal>? = null
            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT || reader.localName != "Cube") continue
                reader["time"]?.let { time ->
                    val day = runCatching { LocalDate.parse(time) }.getOrNull() ?: throw StrangeRates("it has a day that can't be read")
                    val found = TreeMap(mapOf("EUR" to BigDecimal.ONE))
                    if (days.put(day, RateDay(day, found)) != null) throw StrangeRates("it has $day twice")
                    rates = found
                }
                val currency = reader["currency"]?.takeIf(CURRENCY::matches) ?: continue
                val rate = reader["rate"]?.takeIf(RATE::matches)?.let(::BigDecimal)?.takeIf { it.signum() > 0 } ?: continue
                val before = rates ?: throw StrangeRates("it has a rate without a day")
                // Without zeros at the end, as one of the bank's files has them and another doesn't.
                if (currency != "EUR" && before.put(currency, BigDecimal(rate.stripTrailingZeros().toPlainString())) != null) {
                    throw StrangeRates("it has $currency twice on a day")
                }
            }
        } catch (e: XMLStreamException) {
            throw StrangeRates("it isn't whole, or isn't XML")
        }
        if (days.isEmpty()) throw StrangeRates("it has no days")
        return days.values.toList()
    }

    private operator fun XMLStreamReader.get(attribute: String): String? = getAttributeValue(null, attribute)
}
