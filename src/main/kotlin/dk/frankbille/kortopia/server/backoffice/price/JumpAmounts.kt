package dk.frankbille.kortopia.server.backoffice.price

/** A jump of a series, to see whether another was its way there or back. */
data class JumpAmounts(
    val seriesId: Int,
    val day: Int,
    val amountBefore: Int,
    val amount: Int,
)
