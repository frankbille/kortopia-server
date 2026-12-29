package dk.frankbille.kortopia.server.rates

import dk.frankbille.kortopia.server.db.Database
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.time.LocalDate
import java.util.TreeMap

/** A day as it is stored, with the [rates] as the app gets them. */
class SavedRates(val day: LocalDate, val rates: String)

/** The exchange rates we have, a row for each day. */
@Component
class Rates(private val db: Database, private val json: ObjectMapper) {
    fun latest(): SavedRates? = db.jdbc.query("SELECT day, rates FROM exchange_rate ORDER BY day DESC LIMIT 1") { rs, _ -> row(rs) }.firstOrNull()

    /** The oldest first. */
    fun between(from: LocalDate?, to: LocalDate?): List<SavedRates> = db.jdbc.query(
        "SELECT day, rates FROM exchange_rate WHERE day >= ? AND day <= ? ORDER BY day", { rs, _ -> row(rs) },
        from?.toEpochDay() ?: Int.MIN_VALUE.toLong(), to?.toEpochDay() ?: Int.MAX_VALUE.toLong(),
    )

    /** The last [count] days, the oldest first. */
    fun last(count: Int): List<RateDay> =
        db.jdbc.query("SELECT day, rates FROM exchange_rate ORDER BY day DESC LIMIT ?", { rs, _ -> row(rs) }, count).reversed().map { saved ->
            RateDay(saved.day, saved.rates.let(json::readTree).properties().associateTo(TreeMap()) { (currency, rate) -> currency to rate.asString().toBigDecimal() })
        }

    /** All of them or none. */
    fun save(days: List<RateDay>) = db.write {
        db.jdbc.batchUpdate(
            "INSERT INTO exchange_rate (day, rates) VALUES (?, ?) ON CONFLICT (day) DO UPDATE SET rates = excluded.rates",
            days.map { arrayOf<Any>(it.day.toEpochDay(), text(it)) },
        )
    }

    /** By hand, so that a number is written just as the source has it. The currencies are three letters and in order. */
    private fun text(day: RateDay) = day.rates.entries.joinToString(",", "{", "}") { (currency, rate) -> "\"$currency\":${rate.toPlainString()}" }

    private fun row(rs: ResultSet) = SavedRates(LocalDate.ofEpochDay(rs.getLong(1)), rs.getString(2))
}
