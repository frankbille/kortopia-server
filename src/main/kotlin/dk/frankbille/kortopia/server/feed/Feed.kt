package dk.frankbille.kortopia.server.feed

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** The rows of cards, prices or fingerprints that changed, in order. See `feed` in the first migration. */
@Entity
@Table(name = "feed")
class Feed(
    @Id
    val name: String,
    /** The number of the last change. */
    @Column(name = "rev")
    val revision: Long,
)
