package dk.frankbille.kortopia.server.card

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * A card as the app gets it, as JSON in [body]. One that is removed stays, so that phones hear of it. Cards are written
 * many at a time, so nothing changes them here.
 */
@Entity
@Table(name = "card")
class Card(
    @Id
    val id: String,
    val setId: String,
    val language: String,
    val position: Int,
    val body: String,
    /** Fields that only the answer about a single card has. */
    val details: String,
    /** The checksum of the picture. */
    val smallImage: String?,
    val largeImage: String?,
    @Column(name = "removed")
    val isRemoved: Boolean,
    /** The number of the last change in the feed of the cards. */
    @Column(name = "rev")
    val revision: Long,
    val updatedAt: Long,
)
