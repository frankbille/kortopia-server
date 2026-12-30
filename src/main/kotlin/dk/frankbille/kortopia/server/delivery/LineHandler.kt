package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import tools.jackson.databind.node.ObjectNode

/**
 * What is special for lines of one kind, such as cards or prices. There is a new one for each delivery, so it can remember
 * what it has seen.
 */
interface LineHandler<T : Any> {

    val feedName: FeedName

    /** How many are read, compared and written together. All of them are in memory meanwhile. */
    val linesAtOnce: Int
        get() = 1000

    /** What the line is about, if it can be read, for the list of refused lines. */
    fun findItemId(line: ObjectNode): String?

    /** Checks a line. One that isn't right is refused with a [LineRefusedException]. */
    fun read(line: ObjectNode): T

    /** What may only be there once in a delivery. */
    fun getUniqueKey(item: T): String

    /** Writes a chunk of good lines, and counts them. */
    fun save(
        lines: List<ReadLine<T>>,
        change: Change,
        tally: DeliveryTally,
    )

    /** What is left to do when all lines are written, in the same transaction. */
    fun finish() = Unit
}
