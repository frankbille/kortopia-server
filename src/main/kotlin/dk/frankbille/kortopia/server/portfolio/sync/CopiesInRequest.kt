package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.portfolio.copy.CopyState
import dk.frankbille.kortopia.server.portfolio.copy.MOST_COPIES
import dk.frankbille.kortopia.server.portfolio.copy.NewCopy
import dk.frankbille.kortopia.server.portfolio.copy.PastCopy
import dk.frankbille.kortopia.server.portfolio.copy.TooManyCopiesException
import dk.frankbille.kortopia.server.portfolio.copy.checkCard
import dk.frankbille.kortopia.server.portfolio.copy.checkCondition
import dk.frankbille.kortopia.server.portfolio.copy.checkTime
import dk.frankbille.kortopia.server.portfolio.copy.checkUuid
import dk.frankbille.kortopia.server.portfolio.copy.checkVersion
import dk.frankbille.kortopia.server.portfolio.copy.findUuid
import dk.frankbille.kortopia.server.portfolio.grading.checkGrading

/**
 * The copies a request is about, as they become while its changes are taken in.
 *
 * @param storedCount how many copies the user has, with those that were removed. Only needed when some are added
 * @param receivedAt the time now. A phone whose clock is ahead can't do anything later than that
 * @param storedChangeTimes when a copy that is saved became what it is
 */
class CopiesInRequest(
    storedStates: Map<String, CopyState>,
    storedCount: Long,
    private val receivedAt: Long,
    storedChangeTimes: Map<String, Long>,
) {

    val states = HashMap(storedStates)

    val addedCopies = LinkedHashMap<String, NewCopy>()

    /** What copies were until now. For the value of each day. */
    val past = mutableListOf<PastCopy>()

    /** From when the portfolio is another one, for the value of each day. */
    var changedFrom: Long? = null
        private set

    /**
     * Copies that were added again although they are removed, or that the phone still has something to say about although
     * another user has them now. The phone is told in this very answer: the removal may be older than its cursor, as when it
     * sends its copies again after `cursor_expired`, and it would keep them for ever.
     */
    private val sentButRemovedIds = mutableListOf<String>()

    private var count = storedCount

    private val changeTimes = HashMap(storedChangeTimes)

    /** Throws what is wrong with the change, and then nothing is changed. */
    fun apply(input: PortfolioChangeInput) {
        val movedId = findUuid(input.copy)?.takeIf { states[it]?.isMovedAway == true }
        if (movedId != null) {
            // Another user has it now, so nothing from here changes it, and nothing brings it back.
            sentButRemovedIds += movedId
            return
        }
        when (input.type) {
            "add" -> addCopy(input)
            "change" -> changeCopy(input)
            "remove" -> removeCopy(input)
            "restore" -> restoreCopy(input)
            else -> throw InvalidInputException("type must be add, change, remove or restore")
        }
    }

    /** Those of them that weren't restored by a later change. */
    fun findSentButStillRemoved(): List<String> = sentButRemovedIds.filter { states.getValue(it).removedAt != null }

    private fun addCopy(input: PortfolioChangeInput) {
        val id = checkUuid(input.copy, "copy")
        val card = checkCard(input.card)
        val state =
            CopyState(
                version = checkVersion(input.version),
                condition = input.condition?.let(::checkCondition),
                grading = input.grading?.let(::checkGrading),
                removedAt = null,
            )
        val addedAt = minOf(checkTime(input.at, "at"), receivedAt)
        val existing = states[id]
        // It is there, whatever has happened to it since.
        if (existing != null) {
            if (existing.removedAt != null) {
                sentButRemovedIds += id
            }
            return
        }
        countOneMore()
        states[id] = state
        addedCopies[id] = NewCopy(id, card, state, addedAt)
        changeTimes[id] = addedAt
        markChangedFrom(addedAt)
    }

    private fun changeCopy(input: PortfolioChangeInput) {
        val id = checkUuid(input.copy, "copy")
        if (input.version == null && input.condition == null && input.grading == null) {
            throw InvalidInputException("version, condition or grading is needed")
        }
        val version = input.version?.let(::checkVersion)
        val condition = input.condition?.let(::checkCondition)
        val grading = input.grading?.let(::checkGrading)
        val before = findState(id)
        val after =
            before.copy(
                version = version ?: before.version,
                // Empty text was sent to say that it isn't set any more.
                condition = if (input.condition == null) before.condition else condition,
                // An app that doesn't know of gradings sends none, and one that takes it away says so.
                grading = if (input.grading == null) before.grading else grading,
            )
        if (after == before) {
            return
        }
        states[id] = after
        if (after.withoutNumber() == before.withoutNumber()) {
            return
        }
        // The last one to arrive wins, so it can't be from before the one that it replaces.
        val sentAt = input.at?.takeIf { it in 1..receivedAt } ?: receivedAt
        val changedAt = maxOf(sentAt, changeTimes.getValue(id))
        changeTimes[id] = changedAt
        past +=
            PastCopy(
                copyId = id,
                untilAt = changedAt,
                version = before.version,
                condition = before.condition,
                gradingCompany = before.grading?.company,
                gradingGrade = before.grading?.grade,
            )
        markChangedFrom(changedAt)
    }

    private fun removeCopy(input: PortfolioChangeInput) {
        val id = checkUuid(input.copy, "copy")
        val removedAt = minOf(checkTime(input.at, "at"), receivedAt)
        val before = findState(id)
        if (before.removedAt != null) {
            return
        }
        states[id] = before.copy(removedAt = removedAt)
        markChangedFrom(removedAt)
    }

    private fun restoreCopy(input: PortfolioChangeInput) {
        val id = checkUuid(input.copy, "copy")
        val before = findState(id)
        states[id] = before.copy(removedAt = null)
        before.removedAt?.let(::markChangedFrom)
    }

    private fun markChangedFrom(time: Long) {
        changedFrom = minOf(time, changedFrom ?: time)
    }

    private fun findState(id: String): CopyState = states[id] ?: throw UnknownCopyException()

    private fun countOneMore() {
        if (count >= MOST_COPIES) {
            throw TooManyCopiesException()
        }
        count++
    }
}
