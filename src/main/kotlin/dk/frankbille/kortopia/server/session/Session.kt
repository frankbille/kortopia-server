package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * One device that somebody is signed in on with the app.
 *
 * Many requests of the same phone can come at once, and others can end the session meanwhile. So it is never changed by
 * changing this object, but in one step in the database, which also says whether the row was still as expected: see
 * [SessionRepository].
 */
@Entity
@Table(name = "session")
class Session(
    @Id
    private val id: String,
    val userId: String,
    val keyHash: String,
    val device: String,
    val signedInAt: Long,
    val lastUsedAt: Long,
    val expiresAt: Long,
) : AssignedIdEntity<String>() {

    /** From a renewal, until the new key is used the first time. */
    val nextHash: String? = null

    /** Whose the refresh token is. */
    val identityId: String? = null

    /** The name in the settings of the provider that gave it. */
    val tokenProvider: String? = null

    val refreshToken: String? = null

    /** Opens the token, and is itself opened by the key of [keyHash]. */
    val tokenKey: String? = null

    /** The same by the key of [nextHash]. */
    val nextTokenKey: String? = null

    /** The provider's last good answer for this session. */
    val confirmedAt: Long? = null

    /** Not before this is the provider asked again. */
    @Column(name = "ask_at")
    val askProviderAt: Long? = null

    override fun getId(): String = id
}
