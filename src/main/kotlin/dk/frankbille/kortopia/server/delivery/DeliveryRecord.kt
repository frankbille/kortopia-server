package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** A delivery as administrators see it. Requests with pictures share one: see [DeliveryRecordService]. */
@Entity
@Table(name = "delivery")
class DeliveryRecord(
    @Id
    private val id: String,
    val kind: String,
    val about: String?,
    val keyId: String,
    val keyName: String,
    val beganAt: Long,
    val endedAt: Long,
    val requests: Int,
    val outcome: String,
    val note: String?,
    val added: Int,
    val changed: Int,
    val unchanged: Int,
    val removed: Int,
    val refused: Int,
) : AssignedIdEntity<String>() {

    override fun getId(): String = id
}
