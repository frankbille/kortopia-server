package dk.frankbille.kortopia.server.price.statistics

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** Whether the totals of a day have to be worked out. */
@Entity
@Table(name = "price_day_work")
class PriceDayWork(
    /** Counted from 1970. */
    @Id
    val day: Int,
    @Column(name = "todo")
    val isMarked: Boolean,
    /** The day after has to be compared with this one again, whatever comes out of it. */
    @Column(name = "follow")
    val isNextDayToFollow: Boolean,
    /** How many times it was marked. It is another when something changed while the day was worked out. */
    val marks: Long,
    val doneAt: Long,
)
