package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDate

/** The exchange rates of one day, as they are stored. */
@Entity
@Table(name = "exchange_rate")
class ExchangeRates(
    /** The day the bank gives them for, as days since 1970. */
    @Id
    val day: Int,
    /** JSON, just as the app gets it. */
    val rates: String,
) : AssignedIdEntity<Int>() {

    override fun getId(): Int = day

    val date: LocalDate
        get() = LocalDate.ofEpochDay(day.toLong())
}
