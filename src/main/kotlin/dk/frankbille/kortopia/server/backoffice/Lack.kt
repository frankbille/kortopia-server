package dk.frankbille.kortopia.server.backoffice

/** What a card can lack. */
enum class Lack(
    val what: String,
) {
    PICTURES("picture"),
    PRICES("price"),
    ;

    fun countHaving(counts: CardCounts): Long = if (this == PICTURES) counts.pictures else counts.prices

    fun countLacking(counts: CardCounts): Long = counts.cards - countHaving(counts)

    /** Those that had it before. A picture is never taken away again. */
    fun countLost(counts: CardCounts): Long = if (this == PICTURES) 0 else counts.lost
}
