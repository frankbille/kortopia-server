package dk.frankbille.kortopia.server.price.statistics

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface PriceDayTotalRepository : JpaRepository<PriceDayTotal, PriceDayTotalId> {

    fun findByIdSourceAndIdCurrency(
        source: String,
        currency: String,
    ): List<PriceDayTotal>

    @Query(
        """
        SELECT MAX(total.id.day) FROM PriceDayTotal total
        WHERE total.id.source = :source AND total.id.currency = :currency AND total.id.day < :day
        """,
    )
    fun findDayBefore(
        source: String,
        currency: String,
        day: Int,
    ): Int?

    @Query(
        """
        SELECT MIN(total.id.day) FROM PriceDayTotal total
        WHERE total.id.source = :source AND total.id.currency = :currency AND total.id.day > :day
        """,
    )
    fun findDayAfter(
        source: String,
        currency: String,
        day: Int,
    ): Int?

    /** What the day after is compared with. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.price.statistics.PriceDaySum(total.id, total.prices, total.value)
        FROM PriceDayTotal total
        WHERE total.id.day = :day
        """,
    )
    fun findSums(day: Int): Set<PriceDaySum>

    @Modifying
    @Query("DELETE FROM PriceDayTotal total WHERE total.id.day = :day")
    fun deleteDay(day: Int)
}
