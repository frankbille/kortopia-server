package dk.frankbille.kortopia.server.rate

import java.io.InputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.TreeMap
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

private val CURRENCY = Regex("[A-Z]{3}")
private val RATE = Regex("[0-9]{1,9}(\\.[0-9]{1,9})?")

/**
 * Reads the European Central Bank's file: a `Cube` for each day, with a `Cube` for each currency.
 *
 * A rate that can't be read is left out, and [RateJudge] then sees that it is missing. Without knowing the day, nothing
 * in the file can be used.
 */
object BankFileReader {

    private val inputFactory =
        XMLInputFactory
            .newDefaultFactory()
            .apply {
                // A file from outside must not be able to make the server read other files or addresses.
                setProperty(XMLInputFactory.SUPPORT_DTD, false)
                setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
            }

    /** The days in order, the oldest first. */
    fun read(file: InputStream): List<DailyRates> {
        val days = TreeMap<LocalDate, DailyRates>()
        try {
            val reader = inputFactory.createXMLStreamReader(file)
            var rates: MutableMap<String, BigDecimal>? = null
            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT || reader.localName != "Cube") continue
                reader.findAttribute("time")?.let { rates = addDay(days, it) }
                addRate(reader, rates)
            }
        } catch (e: XMLStreamException) {
            throw StrangeRatesException("it isn't whole, or isn't XML")
        }
        if (days.isEmpty()) {
            throw StrangeRatesException("it has no days")
        }
        return days.values.toList()
    }

    /** The rates of the new day, to fill in. */
    private fun addDay(
        days: MutableMap<LocalDate, DailyRates>,
        time: String,
    ): MutableMap<String, BigDecimal> {
        val day =
            runCatching { LocalDate.parse(time) }.getOrNull()
                ?: throw StrangeRatesException("it has a day that can't be read")
        val rates = TreeMap(mapOf("EUR" to BigDecimal.ONE))
        if (days.put(day, DailyRates(day, rates)) != null) {
            throw StrangeRatesException("it has $day twice")
        }
        return rates
    }

    /** @param rates of the day the reader is in, or null before the first day */
    private fun addRate(
        reader: XMLStreamReader,
        rates: MutableMap<String, BigDecimal>?,
    ) {
        val currency = reader.findAttribute("currency")?.takeIf(CURRENCY::matches) ?: return
        val rate =
            reader
                .findAttribute("rate")
                ?.takeIf(RATE::matches)
                ?.let(::BigDecimal)
                ?.takeIf { it.signum() > 0 }
                ?: return
        if (rates == null) {
            throw StrangeRatesException("it has a rate without a day")
        }
        // Without zeros at the end, as one of the bank's files has them and another doesn't.
        if (currency != "EUR" && rates.put(currency, BigDecimal(rate.stripTrailingZeros().toPlainString())) != null) {
            throw StrangeRatesException("it has $currency twice on a day")
        }
    }

    private fun XMLStreamReader.findAttribute(name: String): String? = getAttributeValue(null, name)
}

class StrangeRatesException(
    why: String,
) : Exception(why)
