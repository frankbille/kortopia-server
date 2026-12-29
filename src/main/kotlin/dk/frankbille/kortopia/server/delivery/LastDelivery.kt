package dk.frankbille.kortopia.server.delivery

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** When something of each kind last arrived. */
@Entity
@Table(name = "last_delivery")
class LastDelivery(
    @Id
    val kind: String,
    @Column(name = "at")
    val arrivedAt: Long,
)
