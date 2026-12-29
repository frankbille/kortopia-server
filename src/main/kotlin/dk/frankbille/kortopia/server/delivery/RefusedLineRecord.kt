package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** One of the first lines that were refused in a delivery. */
@Entity
@Table(name = "delivery_refused")
class RefusedLineRecord(
    @EmbeddedId
    private val id: RefusedLineRecordId,
    val line: Int,
    val item: String?,
    val code: String,
    val detail: String,
) : AssignedIdEntity<RefusedLineRecordId>() {

    override fun getId(): RefusedLineRecordId = id
}
