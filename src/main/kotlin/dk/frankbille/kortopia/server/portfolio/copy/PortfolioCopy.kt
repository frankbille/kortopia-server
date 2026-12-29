package dk.frankbille.kortopia.server.portfolio.copy

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/**
 * One physical copy of a card in a portfolio. Only what is counted is here, and it is only read: the portfolio is
 * written in the package `portfolio`, with SQL, until that is rewritten.
 */
@Entity
@Table(name = "portfolio_copy")
@IdClass(PortfolioCopyId::class)
class PortfolioCopy(
    @Id
    val userId: String,
    @Id
    val id: String,
    /** A portfolio may hold a card the server doesn't know. */
    val cardId: String,
    val addedAt: Long,
    /** Null for a copy the user has now. */
    val removedAt: Long?,
)
