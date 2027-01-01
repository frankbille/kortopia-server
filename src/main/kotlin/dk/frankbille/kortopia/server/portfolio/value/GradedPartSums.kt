package dk.frankbille.kortopia.server.portfolio.value

/** The numbers of one source of graded prices. The first place is the day before the first one that was asked for. */
class GradedPartSums(
    size: Int,
) {

    val value = LongArray(size)
    val copies = IntArray(size)
    val fromPrices = LongArray(size)
}
