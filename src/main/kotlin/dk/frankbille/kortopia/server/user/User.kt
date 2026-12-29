package dk.frankbille.kortopia.server.user

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.DynamicUpdate
import java.text.Normalizer
import java.util.Locale

/** [DynamicUpdate]: only the columns that changed are written, as others change the rest of the row meanwhile. */
@Entity
@Table(name = "app_user")
@DynamicUpdate
class User(
    @Id
    private val id: String,
    val username: String,
    email: String?,
    isEmailTrusted: Boolean,
    var passwordHash: String?,
    @Column(name = "administrator")
    var isAdministrator: Boolean,
    val createdAt: Long,
) : AssignedIdEntity<String>() {

    /** For comparing. No two users have the same. */
    val usernameKey: String = keyOf(username)

    var email: String? = email
        protected set

    var emailKey: String? = email?.let(::keyOf)
        protected set

    /** Written by an administrator, so a provider's verified email may be matched with it. */
    @Column(name = "email_trusted")
    var isEmailTrusted: Boolean = isEmailTrusted
        protected set

    @Column(name = "disabled")
    var isDisabled: Boolean = false

    /** The number of the last change to the portfolio, as in a feed. Only changed while the row is locked. */
    @Column(name = "portfolio_rev")
    val portfolioRevision: Long = 0

    val hasPassword: Boolean
        get() = passwordHash != null

    override fun getId(): String = id

    /** Only an administrator may write it. */
    fun changeEmail(newEmail: String?) {
        email = newEmail
        emailKey = newEmail?.let(::keyOf)
        isEmailTrusted = newEmail != null
    }

    companion object {

        /** The same for what looks the same: capitals, and different ways to write a character. */
        fun keyOf(text: String): String =
            Normalizer
                .normalize(text.trim(), Normalizer.Form.NFKC)
                .lowercase(Locale.ROOT)
    }
}
