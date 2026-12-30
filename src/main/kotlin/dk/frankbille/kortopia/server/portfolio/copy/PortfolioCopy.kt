package dk.frankbille.kortopia.server.portfolio.copy

import dk.frankbille.kortopia.server.portfolio.grading.Grading
import jakarta.persistence.Column
import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/**
 * Instead of the time in `removedAt`, for a copy that was moved to another user with the whole portfolio. The row stays, as
 * the first user's phones have to hear that the copy is gone, and nothing they send may bring it back. No phone can send this
 * time, and a copy that was removed then has never counted in the value of any day.
 */
const val MOVED_AWAY = 0L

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
    val condition: CardCondition?,
    /** Null for a copy that isn't graded. */
    @Embedded
    val grading: Grading?,
    val addedAt: Long,
    /** Null for a copy the user has now, and [MOVED_AWAY] for one that another user got. */
    val removedAt: Long?,
    /** The number of the last change, as in a feed. */
    @Column(name = "rev")
    val revision: Long,
)
