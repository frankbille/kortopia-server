package dk.frankbille.kortopia.server.image

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class CardImageId(
    val cardId: String,
    /** The id of an [ImageSize]. */
    val size: String,
) : Serializable
