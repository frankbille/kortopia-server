package dk.frankbille.kortopia.server.portfolio.value

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** What has to be worked out for a user. */
@Entity
@Table(name = "portfolio_value_work")
class PortfolioValueWork(
    @Id
    val userId: String,
    /** The number of the last change to the user's days. */
    @Column(name = "rev")
    val revision: Long,
    /** The same for the days with graded prices. */
    @Column(name = "graded_rev")
    val gradedRevision: Long,
    /** This day and all after it. Null: nothing to do. */
    val fromDay: Int?,
    /** How many times it was said, to see whether something changed while it was worked out. */
    val marks: Long,
)
