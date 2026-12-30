package dk.frankbille.kortopia.server.provider

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface SignInAttemptRepository : JpaRepository<SignInAttempt, String> {

    fun findByStateHashAndProviderAndCodeHashIsNullAndExpiresAtGreaterThan(
        stateHash: String,
        provider: String,
        now: Long,
    ): SignInAttempt?

    @Query(
        """
        SELECT attempt FROM SignInAttempt attempt
        WHERE attempt.codeHash = :codeHash AND attempt.expiresAt > :now AND attempt.isForBackoffice = FALSE
        """,
    )
    fun findFinished(
        codeHash: String,
        now: Long,
    ): SignInAttempt?

    /** The person has come back. 0 if they have already, as only one answer counts. */
    @Modifying
    @Query(
        """
        UPDATE SignInAttempt attempt
        SET attempt.codeHash = :codeHash, attempt.issuer = :issuer, attempt.subject = :subject, attempt.email = :email,
            attempt.isEmailVerified = :isEmailVerified, attempt.preferredName = :preferredName,
            attempt.isInUsersGroup = :isInUsersGroup, attempt.refreshToken = :refreshToken,
            attempt.picture = :picture, attempt.expiresAt = :expiresAt
        WHERE attempt.stateHash = :stateHash AND attempt.codeHash IS NULL AND attempt.isForBackoffice = FALSE
        """,
    )
    fun savePerson(
        stateHash: String,
        codeHash: String,
        issuer: String,
        subject: String,
        email: String?,
        isEmailVerified: Boolean,
        preferredName: String?,
        isInUsersGroup: Boolean?,
        refreshToken: String?,
        picture: String?,
        expiresAt: Long,
    ): Int

    /** 1 for the one who used it up, and 0 for everybody who was too late. */
    @Modifying
    @Query("DELETE FROM SignInAttempt attempt WHERE attempt.stateHash = :stateHash")
    fun deleteAttempt(stateHash: String): Int

    @Modifying
    @Query("DELETE FROM SignInAttempt attempt WHERE attempt.issuer = :issuer AND attempt.subject = :subject")
    fun deleteAttemptsOfPerson(
        issuer: String,
        subject: String,
    )

    @Modifying
    @Query("DELETE FROM SignInAttempt attempt WHERE attempt.expiresAt <= :now")
    fun deleteExpired(now: Long)
}
