package dk.frankbille.kortopia.server.portfolio.value

import jakarta.persistence.Column
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** What a portfolio was worth on a day. It is written many days at a time, by [PortfolioValueBatchRepository]. */
@Entity
@Table(name = "portfolio_value")
class PortfolioValue(
    @EmbeddedId
    val id: PortfolioValueId,
    val value: Long,
    val copies: Int,
    val unpriced: Int,
    val olderPrice: Int,
    val fromPrices: Long?,
    val fromCards: Long?,
    /** The number of the last change to the row, as in a feed. */
    @Column(name = "rev")
    val revision: Long,
)
