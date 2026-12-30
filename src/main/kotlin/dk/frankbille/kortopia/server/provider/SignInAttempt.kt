package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * A sign-in that was begun and isn't finished. From when the person has come back from the provider, it also has who
 * they are and [codeHash], and waits for the app to fetch it.
 */
@Entity
@Table(name = "oidc_attempt")
class SignInAttempt(
    @Id
    val stateHash: String,
    val provider: String,
    val nonce: String,
    /** PKCE between the server and the provider. */
    val verifier: String,
    /** The browser that began must be the one that comes back. */
    val browserHash: String,
    /** PKCE between the app and the server. */
    val appChallenge: String,
    val appState: String,
    val expiresAt: Long,
    @Column(name = "backoffice")
    val isForBackoffice: Boolean,
) : AssignedIdEntity<String>() {

    val codeHash: String? = null
    val issuer: String? = null
    val subject: String? = null
    val email: String? = null

    @Column(name = "email_verified")
    val isEmailVerified: Boolean? = null

    val preferredName: String? = null

    /** Null when no group decides. */
    @Column(name = "in_users_group")
    val isInUsersGroup: Boolean? = null

    /** Can only be read with the code of [codeHash]. */
    val refreshToken: String? = null

    /** Where their picture is. */
    val picture: String? = null

    override fun getId(): String = stateHash
}
