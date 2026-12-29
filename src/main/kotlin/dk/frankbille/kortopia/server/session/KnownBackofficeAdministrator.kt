package dk.frankbille.kortopia.server.session

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/** Somebody who has been in the backoffice, and nobody has said since that they no longer may. */
@Entity
@Table(name = "backoffice_administrator")
@IdClass(KnownBackofficeAdministratorId::class)
class KnownBackofficeAdministrator(
    @Id
    val issuer: String,
    @Id
    val subject: String,
    /** Never a whole email. */
    val name: String,
    /** The last time. */
    val signedInAt: Long,
)
