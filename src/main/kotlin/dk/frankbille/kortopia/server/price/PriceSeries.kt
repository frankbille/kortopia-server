package dk.frankbille.kortopia.server.price

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * The prices of one version of a card from one source, with the latest of them. Prices are written many at a time, so
 * nothing changes them here.
 */
@Entity
@Table(name = "price_series")
class PriceSeries(
    @Id
    val id: Int,
    val cardId: String,
    val language: String,
    val version: String,
    val source: String,
    val currency: String,
    /** The day of the latest price, counted from 1970. */
    val day: Int,
    val market: Int?,
    val low: Int?,
    /** The number of the last change in the feed of the prices. */
    @Column(name = "rev")
    val revision: Long,
)
