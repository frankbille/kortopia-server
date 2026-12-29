package dk.frankbille.kortopia.server.price

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** Where prices come from, and the last day there are any from there. */
@Entity
@Table(name = "price_source")
class PriceSource(
    @EmbeddedId
    private val id: PriceSourceId,
    /** Counted from 1970. */
    var day: Int,
) : AssignedIdEntity<PriceSourceId>() {

    override fun getId(): PriceSourceId = id
}
