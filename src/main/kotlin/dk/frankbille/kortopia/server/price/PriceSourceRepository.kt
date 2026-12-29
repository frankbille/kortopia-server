package dk.frankbille.kortopia.server.price

import org.springframework.data.jpa.repository.JpaRepository

interface PriceSourceRepository : JpaRepository<PriceSource, PriceSourceId> {

    fun findAllByOrderByIdSourceAscIdCurrencyAsc(): List<PriceSource>
}
