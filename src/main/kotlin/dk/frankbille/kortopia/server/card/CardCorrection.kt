package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * The corrections of one card, kept beside what was delivered: [fields] has the corrected fields, and `card.body`
 * stays what the source delivered. See [CardCorrectionService] and `card.correction.CardCorrectionWriteService`.
 */
@Entity
@Table(name = "card_correction")
class CardCorrection(
    @Id
    private val cardId: String,
    fields: String,
    revision: Long,
    updatedAt: Long,
) : AssignedIdEntity<String>() {

    /** JSON object: each corrected field with its value, who made it and when; "versions" holds the added ones. */
    var fields: String = fields
        protected set

    /** The number of the last change in the feed of the cards. A form that was opened before it is out of date. */
    @Column(name = "rev")
    var revision: Long = revision
        protected set

    var updatedAt: Long = updatedAt
        protected set

    override fun getId(): String = cardId

    fun change(
        newFields: String,
        newRevision: Long,
        now: Long,
    ) {
        fields = newFields
        revision = newRevision
        updatedAt = now
    }
}
