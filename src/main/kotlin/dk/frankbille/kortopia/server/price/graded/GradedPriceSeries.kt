package dk.frankbille.kortopia.server.price.graded

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * The prices for one company and grade of one version of a card from one source, with the latest of them. Never in
 * `price_series`, so that nothing can take one for the price of a card that isn't graded. Prices are written many at a
 * time, so nothing changes them here.
 */
@Entity
@Table(name = "graded_price_series")
class GradedPriceSeries(
    @Id
    val id: Int,
    val cardId: String,
    val version: String,
    /** Codes of a `GradingCompany` and one of its grades. Text, as in a portfolio. */
    val company: String,
    val grade: String,
    val source: String,
    val currency: String,
    /** The day of the latest price, counted from 1970. */
    val day: Int,
    val market: Int?,
    val low: Int?,
    /** The number of the last change in the feed of these prices. A new day is a change, other than for ordinary prices. */
    @Column(name = "rev")
    val revision: Long,
)
