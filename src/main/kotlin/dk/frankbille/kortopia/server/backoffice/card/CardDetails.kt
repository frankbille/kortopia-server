package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardRow
import dk.frankbille.kortopia.server.backoffice.OtherName
import dk.frankbille.kortopia.server.backoffice.SetInfo

/** Everything about one card. [extra] is what the server doesn't look at, as it was sent. */
data class CardDetails(
    val card: CardRow,
    val set: SetInfo,
    val names: List<OtherName>,
    val facts: List<FactRow>,
    val pictures: List<PictureRow>,
    val extra: String?,
    val corrections: CardCorrections,
    val gradedPrices: List<GradedPriceRow>,
) {

    val shown: PictureRow?
        get() = pictures.firstOrNull { it.size == "large" } ?: pictures.firstOrNull()
}
