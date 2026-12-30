package dk.frankbille.kortopia.server.portfolio.grading

import jakarta.persistence.Column
import jakarta.persistence.Embeddable

/**
 * What a company said about a copy. It is one thing: a grade means nothing without its company, and the number belongs to
 * that very slab. So it is always changed as a whole.
 *
 * The codes are text and not a [GradingCompany]. One that this version doesn't know, as after going back to an older one, is
 * then kept and given out as it is.
 */
@Embeddable
data class Grading(
    @Column(name = "grading_company")
    val company: String,
    @Column(name = "grading_grade")
    val grade: String,
    /** On the label. Null when the user hasn't added it. */
    @Column(name = "grading_number")
    val number: String?,
) {

    /** The number says which slab somebody owns, so it must not get into a log by accident. */
    override fun toString(): String = "Grading(company=$company, grade=$grade)"
}
