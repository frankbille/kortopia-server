package dk.frankbille.kortopia.server.portfolio.copy

import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** What a copy was before a change: this version, condition and grade, until then. For the value of each day. */
@Entity
@Table(name = "portfolio_copy_past")
class PortfolioCopyPast(
    @EmbeddedId
    val id: PortfolioCopyPastId,
    val version: String,
    val condition: CardCondition?,
    val gradingCompany: String?,
    val gradingGrade: String?,
)
