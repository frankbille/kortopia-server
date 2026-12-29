package dk.frankbille.kortopia.server.delivery

private const val MOST_REFUSED_IN_THE_ANSWER = 100

/** One refused line of ten is a mistake here and there. More than that is something wrong with all of it. */
private const val LINES_FOR_EACH_REFUSED = 10L

/** Counts what a delivery does. */
class DeliveryTally {

    /** All that were delivered, without blank lines. */
    var lineCount = 0
    var added = 0
    var changed = 0
    var unchanged = 0
    var removed = 0

    private var refusedCount = 0
    private val firstRefused = mutableListOf<RefusedLine>()
    private val refusedInThisChunk = mutableListOf<RefusedLine>()

    fun refuse(refusedLine: RefusedLine) {
        refusedCount++
        refusedInThisChunk.add(refusedLine)
    }

    /** Lines of one chunk can be refused in any order. The answer has the first ones. */
    fun endChunk() {
        refusedInThisChunk.sortBy { it.lineNumber }
        firstRefused.addAll(refusedInThisChunk.take(MOST_REFUSED_IN_THE_ANSWER - firstRefused.size))
        refusedInThisChunk.clear()
    }

    /** For what was refused before the delivery could be saved. Call it last. */
    fun moveRefusedTo(other: DeliveryTally) {
        other.refusedCount += refusedCount
        other.refusedInThisChunk.addAll(refusedInThisChunk)
    }

    /** Why nothing may be saved, or null. */
    fun findObjection(rules: DeliveryRules): DeliveryObjection? =
        when {
            rules.isStrict && refusedCount > 0 -> DeliveryObjection.STRICT
            refusedCount * LINES_FOR_EACH_REFUSED > lineCount -> DeliveryObjection.TOO_MANY_REFUSED
            removed > rules.allowedRemovals -> DeliveryObjection.TOO_MANY_REMOVALS
            else -> null
        }

    fun toResult(objection: DeliveryObjection? = null) =
        DeliveryResult(
            objection = objection,
            added = added,
            changed = changed,
            unchanged = unchanged,
            removed = removed,
            refusedCount = refusedCount,
            refusedLines = firstRefused.toList(),
        )
}
