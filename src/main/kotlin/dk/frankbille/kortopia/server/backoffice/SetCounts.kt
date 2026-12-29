package dk.frankbille.kortopia.server.backoffice

/** A set, with what there is of its cards. */
data class SetCounts(
    val set: SetInfo,
    val counts: CardCounts,
) {

    val group
        get() = CardGroup(set.name, set.address, set.code ?: set.id.substringAfter('/'), set.released, counts)
}
