package dk.frankbille.kortopia.server.portfolio.value

import jakarta.persistence.Column
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/**
 * As [PortfolioValue], with graded prices. It is written many days at a time, by [PortfolioValueBatchRepository].
 */
@Entity
@Table(name = "portfolio_graded_value")
class PortfolioGradedValue(
    @EmbeddedId
    val id: PortfolioValueId,
    val value: Long,
    val copies: Int,
    val unpriced: Int,
    val olderPrice: Int,
    val fromPrices: Long?,
    val fromCards: Long?,
    /** A list of [GradedPart] as JSON. */
    val graded: String,
    /** The number of the last change to the row, as in a feed. */
    @Column(name = "rev")
    val revision: Long,
)
