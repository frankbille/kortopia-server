package dk.frankbille.kortopia.server.backoffice.delivery

import dk.frankbille.kortopia.server.delivery.DeliveryRecord
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** Something was refused, or nothing was saved. */
private const val TROUBLE = "record.refused > 0 OR record.outcome <> 'saved'"

interface DeliveryListRepository : Repository<DeliveryRecord, String> {

    fun count(): Long

    @Query("SELECT COUNT(*) FROM DeliveryRecord record WHERE $TROUBLE")
    fun countWithTrouble(): Long

    fun findById(id: String): DeliveryRecord?

    fun findAllByOrderByBeganAtDescIdDesc(pageable: Pageable): List<DeliveryRecord>

    @Query("SELECT record FROM DeliveryRecord record WHERE $TROUBLE ORDER BY record.beganAt DESC, record.id DESC")
    fun findWithTrouble(pageable: Pageable): List<DeliveryRecord>
}
