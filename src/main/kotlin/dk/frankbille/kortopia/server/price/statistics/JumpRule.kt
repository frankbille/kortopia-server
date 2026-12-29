package dk.frankbille.kortopia.server.price.statistics

object JumpRule {

    /** A price that is this many times what it was looks like a fault, or a price that was that many times what it is... */
    const val TIMES = 10

    /** ...when the higher of the two is at least this, in hundredths. For less, a few cents are many times. */
    const val LOWEST_AMOUNT = 500

    /** The same rule for SQL, for the columns [before] and [after]. */
    fun inSql(
        before: String,
        after: String,
    ) = "((${isMuchMore(after, before)}) OR (${isMuchMore(before, after)}))"

    /** The same as [inSql]. */
    fun isJump(
        before: Long,
        after: Long,
    ): Boolean {
        val higher = maxOf(before, after)
        return higher >= LOWEST_AMOUNT && higher / TIMES >= minOf(before, after)
    }

    /** Divided and not multiplied, as ten times the highest amount is too much for the column. */
    private fun isMuchMore(
        higher: String,
        lower: String,
    ) = "$higher >= $LOWEST_AMOUNT AND $higher / $TIMES >= $lower"
}
