package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "backoffice_session")
class BackofficeSession(
    @Id
    private val id: String,
    val keyHash: String,
    val provider: String,
    val issuer: String,
    val subject: String,
    /** The group that let them in: another one in the settings ends the session. */
    @Column(name = "admins_group")
    val administratorsGroup: String,
    val name: String,
    val signedInAt: Long,
    val expiresAt: Long,
) : AssignedIdEntity<String>() {

    override fun getId(): String = id
}
