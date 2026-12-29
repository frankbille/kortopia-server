package dk.frankbille.kortopia.server.backoffice.delivery

import dk.frankbille.kortopia.server.delivery.RefusedLineRecordRepository
import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import org.springframework.data.domain.Pageable
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

/** What has been delivered, as `DeliveryRecordService` remembers it. Nothing is changed here. */
@Service
class DeliveryPageService(
    private val deliveryListRepository: DeliveryListRepository,
    private val refusedLineRecordRepository: RefusedLineRecordRepository,
) {

    fun countDeliveries(): Long = deliveryListRepository.count()

    /** Those with something refused or not saved. */
    fun countDeliveriesWithTrouble(): Long = deliveryListRepository.countWithTrouble()

    /** Newest first. */
    fun findDeliveries(
        isOnlyWithTrouble: Boolean,
        pageable: Pageable,
    ): List<DeliveryRow> {
        val records =
            if (isOnlyWithTrouble) {
                deliveryListRepository.findWithTrouble(pageable)
            } else {
                deliveryListRepository.findAllByOrderByBeganAtDescIdDesc(pageable)
            }
        return records.map(::DeliveryRow)
    }

    fun getDelivery(deliveryId: String): DeliveryRow =
        deliveryListRepository
            .findById(deliveryId)
            ?.let(::DeliveryRow)
            ?: throw DeliveryNotFoundException()

    fun findRefusedLines(deliveryId: String): List<RefusedLineRow> =
        refusedLineRecordRepository
            .findByIdDeliveryIdOrderByIdNumber(deliveryId)
            .map(::RefusedLineRow)
}

class DeliveryNotFoundException :
    ErrorCodeException(
        "There is no such delivery. Those older than a year are deleted",
        ErrorCode.NOT_FOUND,
        HttpStatus.NOT_FOUND,
    )
