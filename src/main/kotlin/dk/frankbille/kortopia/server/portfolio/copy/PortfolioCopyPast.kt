package dk.frankbille.kortopia.server.portfolio.copy

import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** What a copy was before a change: this version and condition, until then. For the value of each day. */
@Entity
@Table(name = "portfolio_copy_past")
class PortfolioCopyPast(
    @EmbeddedId
    val id: PortfolioCopyPastId,
    val version: String,
    val condition: CardCondition?,
)
