package dk.frankbille.kortopia.server.rate

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ExchangeRatesRepository : JpaRepository<ExchangeRates, Int> {

    fun findFirstByOrderByDayDesc(): ExchangeRates?

    fun findAllByOrderByDayDesc(limit: Limit): List<ExchangeRates>

    fun findByDayBetweenOrderByDayAsc(
        from: Int,
        to: Int,
    ): List<ExchangeRates>

    /** A day that is there already gets the new rates. */
    @Modifying
    @Query(
        "INSERT INTO ExchangeRates (day, rates) VALUES (:day, :rates) " +
            "ON CONFLICT (day) DO UPDATE SET rates = excluded.rates",
    )
    fun insertOrReplace(
        day: Int,
        rates: String,
    )
}
