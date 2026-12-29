package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.user.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

/**
 * For a question with a `BackofficeSession session` and a `User user`: is the person of the session the user? Also when
 * an administrator or they themselves undid that, unless they are another user now: otherwise that would be a way back
 * in for somebody who is turned off.
 */
private const val IS_THE_SAME =
    """
    (
        EXISTS (
            SELECT 1 FROM Identity identity
            WHERE identity.userId = user.id AND identity.issuer = session.issuer AND identity.subject = session.subject
        )
        OR (
            EXISTS (
                SELECT 1 FROM PastIdentity past
                WHERE past.userId = user.id AND past.issuer = session.issuer AND past.subject = session.subject
            )
            AND NOT EXISTS (
                SELECT 1 FROM Identity identity
                WHERE identity.issuer = session.issuer AND identity.subject = session.subject
            )
        )
    )
    """

interface BackofficeSessionRepository : JpaRepository<BackofficeSession, String> {

    /** Not when the user they have here was turned off. */
    @Query(
        """
        SELECT session FROM BackofficeSession session
        WHERE session.keyHash = :keyHash AND session.expiresAt > :now
        AND NOT EXISTS (SELECT 1 FROM User user WHERE user.isDisabled = TRUE AND $IS_THE_SAME)
        """,
    )
    fun findUsableSession(
        keyHash: String,
        now: Long,
    ): BackofficeSession?

    @Modifying
    @Query("DELETE FROM BackofficeSession session WHERE session.id = :id")
    fun deleteSession(id: String)

    @Modifying
    @Query(
        "DELETE FROM BackofficeSession session WHERE session.issuer = :issuer AND session.subject = :subject",
    )
    fun deleteSessionsOfPerson(
        issuer: String,
        subject: String,
    )

    /** @param exceptId of one that goes on, or empty */
    @Modifying
    @Query(
        """
        DELETE FROM BackofficeSession session
        WHERE session.id <> :exceptId
        AND EXISTS (SELECT 1 FROM User user WHERE user.id = :userId AND $IS_THE_SAME)
        """,
    )
    fun deleteSessionsOfUser(
        userId: String,
        exceptId: String,
    )

    @Modifying
    @Query("DELETE FROM BackofficeSession session WHERE session.expiresAt <= :now")
    fun deleteExpired(now: Long)
}
