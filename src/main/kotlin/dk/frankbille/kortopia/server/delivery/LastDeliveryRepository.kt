package dk.frankbille.kortopia.server.delivery

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface LastDeliveryRepository : JpaRepository<LastDelivery, String> {

    @Modifying
    @Query(
        """
        INSERT INTO LastDelivery (kind, arrivedAt)
        VALUES (:kind, :arrivedAt)
        ON CONFLICT (kind) DO UPDATE SET arrivedAt = excluded.arrivedAt
        """,
    )
    fun saveTime(
        kind: String,
        arrivedAt: Long,
    )
}
