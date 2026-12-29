package dk.frankbille.kortopia.server.backoffice.price

data class MoveRow(
    val card: PricedCard,
    val before: Long,
    val now: Long,
) {

    val change
        get() = now - before
}
