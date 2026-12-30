package dk.frankbille.kortopia.server.fingerprint

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/**
 * All the fingerprints that a card has of one [FingerprintMethod]. They are written many at a time, so nothing changes
 * them here.
 */
@Entity
@Table(name = "card_fingerprint")
@IdClass(CardFingerprintId::class)
class CardFingerprint(
    @Id
    val method: String,
    @Id
    val cardId: String,
    val language: String,
    /** How many there are. With 0 the card no longer has any. */
    val amount: Int,
    /** The checksum of the picture that each was made from, as JSON. */
    val pictures: String,
    /** The fingerprints, one after the other. */
    val content: ByteArray,
    /** The number of the last change in the feed of the fingerprints. */
    @Column(name = "rev")
    val revision: Long,
)
