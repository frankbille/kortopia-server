package dk.frankbille.kortopia.server.portfolio.copy

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/**
 * One physical copy of a card in a portfolio. It is only read as an entity: copies are written many at a time, by
 * [PortfolioCopyBatchRepository].
 */
@Entity
@Table(name = "portfolio_copy")
@IdClass(PortfolioCopyId::class)
class PortfolioCopy(
    @Id
    val userId: String,
    /** Made by the phone. */
    @Id
    val id: String,
    /** A portfolio may hold a card the server doesn't know. */
    val cardId: String,
    /** The app's own copy of name, number and set, as JSON: see [SavedCard]. */
    val card: String,
    val version: String,
    /** Empty when not set. */
    val condition: String,
    val addedAt: Long,
    /** Null for a copy the user has now. */
    val removedAt: Long?,
    /** The number of the last change, as in a feed. */
    @Column(name = "rev")
    val revision: Long,
)
