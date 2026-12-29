package dk.frankbille.kortopia.server.delivery

import org.springframework.data.jpa.repository.JpaRepository

interface RefusedLineRecordRepository : JpaRepository<RefusedLineRecord, RefusedLineRecordId> {

    fun findByIdDeliveryIdOrderByIdNumber(deliveryId: String): List<RefusedLineRecord>
}
