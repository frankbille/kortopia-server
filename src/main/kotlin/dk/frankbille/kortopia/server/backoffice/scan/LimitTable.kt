package dk.frankbille.kortopia.server.backoffice.scan

/** Of the bar in a line: the picture is so wide, and stretched. */
private const val BAR_WIDTH = 100

/**
 * What right and wrong answers had, in steps, and what a limit at each step would do to them.
 *
 * @param isLooser whether the question is what a looser limit would let through, as where the scanner asked. Otherwise it
 * is what a stricter one would stop
 */
class LimitTable(
    private val measure: LimitMeasure,
    private val counts: List<MeasuredCount>,
    private val isLooser: Boolean,
    private val isWithLimit: Boolean,
) {

    val right = countWhere { it.isRight }
    val wrong = countWhere { !it.isRight }

    val rows: List<LimitRow> = buildRows()

    private fun buildRows(): List<LimitRow> {
        if (counts.isEmpty()) {
            return emptyList()
        }
        val byStep = counts.groupBy { stepOf(it.value) }
        val mostRight = byStep.values.maxOf { step -> step.count(isRight = true) }
        val mostWrong = byStep.values.maxOf { step -> step.count(isRight = false) }
        return (byStep.keys.min()..byStep.keys.max()).map { step ->
            val here = byStep[step].orEmpty()
            val from = measure.lowest + step * measure.step
            val isBelowAll = step < 0
            LimitRow(
                title =
                    when {
                        isBelowAll -> "Under ${measure.describe(measure.lowest)}"
                        from >= measure.highest -> "${measure.describe(measure.highest)} and more"
                        else -> measure.describe(from)
                    },
                isLimit = isWithLimit && from == measure.limit,
                right = here.count(isRight = true),
                wrong = here.count(isRight = false),
                rightBar = drawBar(here.count(isRight = true), mostRight),
                wrongBar = drawBar(here.count(isRight = false), mostWrong),
                rightMoved = if (isBelowAll) null else countWhere { it.isRight && isMoved(it.value, from) },
                wrongMoved = if (isBelowAll) null else countWhere { !it.isRight && isMoved(it.value, from) },
            )
        }
    }

    /** Would a limit at [from] make it another answer? */
    private fun isMoved(
        value: Int,
        from: Int,
    ): Boolean = if (isLooser) value >= from else value < from

    /** Counted from 0. Everything below the lowest is -1. */
    private fun stepOf(value: Int): Int =
        if (value < measure.lowest) -1 else (minOf(value, measure.highest) - measure.lowest) / measure.step

    private fun countWhere(isCounted: (MeasuredCount) -> Boolean): Long = counts.filter(isCounted).sumOf { it.scans }

    private fun List<MeasuredCount>.count(isRight: Boolean): Long = filter { it.isRight == isRight }.sumOf { it.scans }

    private fun drawBar(
        scans: Long,
        most: Long,
    ): String {
        val width = if (scans == 0L) 0 else maxOf(1, scans * BAR_WIDTH / most)
        return "M0 0H${width}V10H0Z"
    }
}
