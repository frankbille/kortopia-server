package dk.frankbille.kortopia.server.price.statistics

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface PriceJumpRepository : JpaRepository<PriceJump, PriceJumpId> {

    @Modifying
    @Query("DELETE FROM PriceJump jump WHERE jump.id.day = :day")
    fun deleteDay(day: Int)
}
