package dk.frankbille.kortopia.server.delivery

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class RefusedLineRecordId(
    val deliveryId: String,
    val number: Int,
) : Serializable
