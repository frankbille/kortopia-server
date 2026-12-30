package dk.frankbille.kortopia.server.portfolio.copy

import dk.frankbille.kortopia.server.portfolio.grading.Grading

/** What can be changed about a copy. */
data class CopyState(
    val version: String,
    val condition: CardCondition?,
    val grading: Grading?,
    val removedAt: Long?,
) {

    val isMovedAway: Boolean
        get() = removedAt == MOVED_AWAY

    /** The number on the label has nothing to do with what a copy is worth, nor with what is remembered of it. */
    fun withoutNumber(): CopyState = copy(grading = grading?.copy(number = null))
}
