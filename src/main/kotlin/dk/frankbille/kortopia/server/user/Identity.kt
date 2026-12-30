package dk.frankbille.kortopia.server.user

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** Who a user is at a provider. */
@Entity
@Table(name = "identity")
class Identity(
    @Id
    private val id: String,
    val userId: String,
    val issuer: String,
    /** The provider's id for the person; never the email. */
    val subject: String,
    /** The provider's name in the settings. */
    val provider: String,
    val email: String?,
    val createdAt: Long,
    /** When the provider last said that they may use the app. Null when it has said no since. */
    val confirmedAt: Long?,
    /** Where the provider says their picture is. Nobody but the user may see it. */
    val picture: String?,
) : AssignedIdEntity<String>() {

    /** Has the provider given a token to ask with? */
    @Column(name = "refreshes")
    val hasRefreshToken: Boolean = false

    override fun getId(): String = id
}
