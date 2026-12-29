package dk.frankbille.kortopia.server.portfolio.change

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** A change that has been taken in, so that one sent twice does nothing the second time. */
@Entity
@Table(name = "portfolio_change")
class PortfolioChange(
    @EmbeddedId
    private val id: PortfolioChangeId,
    val receivedAt: Long,
) : AssignedIdEntity<PortfolioChangeId>() {

    override fun getId(): PortfolioChangeId = id
}
