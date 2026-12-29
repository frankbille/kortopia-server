package dk.frankbille.kortopia.server.backoffice

private const val STEPS = 4

/**
 * From days and amounts to places in the picture, which is [Chart.WIDTH] wide and [Chart.HEIGHT] high and is then
 * stretched to the page.
 */
class ChartScale(
    val first: Long,
    val last: Long,
    lowest: Long,
    highest: Long,
) {

    private val step: Long =
        generateSequence(1L) { it * 10 }
            .flatMap(::findRoundSteps)
            .first { lowest / it * it + STEPS * it >= highest }
    private val bottom = lowest / step * step

    /** From the top. They are equally far apart, so the page needn't know where each is. */
    val marks: List<Long> = (STEPS downTo 0).map { bottom + it * step }
    val days: List<Long> = if (last - first < 2) (first..last).toList() else listOf(first, (first + last) / 2, last)

    fun placeDay(day: Long): String {
        val place =
            if (first == last) {
                Chart.WIDTH / 2.0
            } else {
                Chart.WIDTH * (day - first).toDouble() / (last - first)
            }
        return writePlace(place)
    }

    fun placeAmount(amount: Long): String =
        writePlace(Chart.HEIGHT * (1 - (amount - bottom).toDouble() / (STEPS * step)))

    /** 1, 2 and 5 times [power], and from 10 also 2.5 times. */
    private fun findRoundSteps(power: Long): Sequence<Long> =
        if (power < 10) {
            sequenceOf(power, power * 2, power * 5)
        } else {
            sequenceOf(power, power * 2, power * 5 / 2, power * 5)
        }

    private fun writePlace(place: Double): String =
        (Math.round(place * 10) / 10.0)
            .toString()
            .removeSuffix(".0")
}
