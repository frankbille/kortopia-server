package dk.frankbille.kortopia.server.backoffice.delivery

import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.delivery.DeliveryRecord

/** A delivery, as a line in the list or on its own page. */
data class DeliveryRow(
    val id: String,
    private val kind: String,
    val about: String?,
    val key: String,
    val beganAt: Long,
    val endedAt: Long,
    val requests: Long,
    private val outcome: String,
    private val note: String?,
    val added: Long,
    val changed: Long,
    val unchanged: Long,
    val removed: Long,
    val refused: Long,
) {

    constructor(record: DeliveryRecord) : this(
        id = record.id,
        kind = record.kind,
        about = record.about,
        key = record.keyName,
        beganAt = record.beganAt,
        endedAt = record.endedAt,
        requests = record.requests.toLong(),
        outcome = record.outcome,
        note = record.note,
        added = record.added.toLong(),
        changed = record.changed.toLong(),
        unchanged = record.unchanged.toLong(),
        removed = record.removed.toLong(),
        refused = record.refused.toLong(),
    )

    val what =
        when (kind) {
            "sets" -> "Sets"
            "cards" -> "Cards"
            "prices" -> "Prices"
            "fingerprints" -> "Fingerprints"
            "graded_prices" -> "Prices for graded cards"
            else -> "Pictures"
        }

    val isPictures
        get() = kind == "images"

    val isSaved
        get() = outcome == "saved"

    val took
        get() = Format.took(endedAt - beganAt)

    /** Why nothing was saved. */
    val why: String
        get() =
            note ?: when (outcome) {
                "strict" -> "Something was refused, and the program asked for all or nothing"
                "too_many_refused" -> "More than 10% was refused"
                "too_many_removals" -> "It would have removed more than the program said"
                "too_large" -> "It was too large"
                "interrupted" -> "The connection was lost before all had come"
                else -> "Something went wrong on the server. Its log says more"
            }
}
