package dk.frankbille.kortopia.server.user

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

/**
 * For a question with a `User user`. No provider's group decides about them, as they are the way in when the provider is
 * away.
 */
const val IS_ADMINISTRATOR_WITH_PASSWORD = "(user.isAdministrator = TRUE AND user.passwordHash IS NOT NULL)"

interface UserRepository : JpaRepository<User, String> {

    fun findAllByOrderByUsernameKeyAsc(): List<User>

    fun findAllByOrderByUsernameKeyAsc(pageable: Pageable): List<User>

    fun findByUsernameKey(usernameKey: String): User?

    fun findByEmailKey(emailKey: String): User?

    fun existsByEmailKeyAndIdNot(
        emailKey: String,
        id: String,
    ): Boolean

    /** What the other administrators that can sign in have for a password. */
    @Query(
        """
        SELECT user FROM User user
        WHERE user.isAdministrator = TRUE AND user.isDisabled = FALSE AND user.id <> :id
        """,
    )
    fun findOtherActiveAdministrators(id: String): List<User>

    /** Changes nothing, and keeps the row until the transaction is over. */
    @Modifying
    @Query("UPDATE User user SET user.portfolioRevision = user.portfolioRevision WHERE user.id = :id")
    fun lock(id: String): Int

    /** The number of the last change to the user's portfolio, or null when there is no such user. */
    @Query("SELECT user.portfolioRevision FROM User user WHERE user.id = :id")
    fun findPortfolioRevision(id: String): Long?

    /** Only while the row is locked. */
    @Modifying
    @Query("UPDATE User user SET user.portfolioRevision = :revision WHERE user.id = :id")
    fun updatePortfolioRevision(
        id: String,
        revision: Long,
    )

    /** The same, but 0 when the user was turned off, got another password or was deleted since they were looked up. */
    @Modifying
    @Query(
        """
        UPDATE User user SET user.isDisabled = user.isDisabled
        WHERE user.id = :id AND user.isDisabled = FALSE AND COALESCE(user.passwordHash, '') = :passwordHash
        """,
    )
    fun lockIfUnchanged(
        id: String,
        passwordHash: String,
    ): Int

    @Modifying
    @Query("UPDATE User user SET user.passwordHash = :passwordHash WHERE user.id = :id")
    fun updatePasswordHash(
        id: String,
        passwordHash: String,
    )

    /** With everything that is theirs: the tables refer to the user with ON DELETE CASCADE. */
    @Modifying
    @Query("DELETE FROM User user WHERE user.id = :id")
    fun deleteUser(id: String): Int
}
