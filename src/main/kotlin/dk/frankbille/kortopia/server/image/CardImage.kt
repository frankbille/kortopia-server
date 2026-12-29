package dk.frankbille.kortopia.server.image

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** A picture of a card. The file itself is in [ImageStore]. */
@Entity
@Table(name = "card_image")
class CardImage(
    @EmbeddedId
    private val id: CardImageId,
    description: ImageDescription,
    updatedAt: Long,
) : AssignedIdEntity<CardImageId>() {

    var sha256: String = description.sha256
        protected set

    var contentType: String = description.contentType
        protected set

    var bytes: Int = description.bytes
        protected set

    var width: Int = description.width
        protected set

    var height: Int = description.height
        protected set

    @Column(name = "derived")
    var isDerived: Boolean = description.isDerived
        protected set

    var updatedAt: Long = updatedAt
        protected set

    override fun getId(): CardImageId = id

    fun replace(
        description: ImageDescription,
        now: Long,
    ) {
        sha256 = description.sha256
        contentType = description.contentType
        bytes = description.bytes
        width = description.width
        height = description.height
        isDerived = description.isDerived
        updatedAt = now
    }
}
