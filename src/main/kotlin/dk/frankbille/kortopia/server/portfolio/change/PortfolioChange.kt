package dk.frankbille.kortopia.server.portfolio.change

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/** A change that has been taken in. Only read here: it is written in the package `portfolio`, with SQL. */
@Entity
@Table(name = "portfolio_change")
@IdClass(PortfolioChangeId::class)
class PortfolioChange(
    @Id
    val userId: String,
    @Id
    val id: String,
    val receivedAt: Long,
)
