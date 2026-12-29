package dk.frankbille.kortopia.server.price.statistics

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** A price that is many times what it was the day before, or the other way round: see [JumpRule]. */
@Entity
@Table(name = "price_jump")
class PriceJump(
    @EmbeddedId
    private val id: PriceJumpId,
    val dayBefore: Int,
    val amountBefore: Int,
    /** There was no market price, so it is the lowest offer. */
    @Column(name = "offer_before")
    val isOfferBefore: Boolean,
    val amount: Int,
    @Column(name = "offer")
    val isOffer: Boolean,
) : AssignedIdEntity<PriceJumpId>() {

    override fun getId(): PriceJumpId = id
}
