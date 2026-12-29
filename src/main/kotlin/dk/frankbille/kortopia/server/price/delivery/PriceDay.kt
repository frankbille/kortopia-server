package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.validation.parseDay
import java.time.LocalDate

private val SOURCE = Regex("[a-z0-9-]{1,40}")
private val CURRENCY = Regex("[A-Z]{3}")

/** What a delivery of prices is about: one source on one day. */
class PriceDay(
    val source: String,
    val currency: String,
    val date: LocalDate,
) {

    val epochDay: Int = date.toEpochDay().toInt()

    override fun toString() = "$source, $currency, $date"

    companion object {

        fun check(
            source: String,
            currency: String,
            day: String,
            today: LocalDate,
        ): PriceDay {
            if (!source.matches(SOURCE)) {
                throw InvalidInputException("'source' may have a-z, 0-9 and -")
            }
            if (!currency.matches(CURRENCY)) {
                throw InvalidInputException("'currency' is three letters, such as EUR")
            }
            val date = parseDay(day) ?: throw InvalidInputException("'day' must be a day such as 2026-12-28")
            // Tomorrow is allowed: it is that somewhere already.
            if (date > today.plusDays(1)) {
                throw InvalidInputException("'day' is in the future")
            }
            return PriceDay(source, currency, date)
        }
    }
}
