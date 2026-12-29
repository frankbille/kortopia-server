package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.user.IS_ADMINISTRATOR_WITH_PASSWORD
import dk.frankbille.kortopia.server.user.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

/**
 * For a question with a `Session session` and its `User user`: does a provider's group, if one decides, still let them
 * use it? See [MembershipService]. Without an issuer that decides, nobody is known by one, and it is always true.
 */
private const val IS_LET_IN =
    """
    (
        $IS_ADMINISTRATOR_WITH_PASSWORD
        OR NOT EXISTS (
            SELECT 1 FROM Identity identity WHERE identity.userId = user.id AND identity.issuer IN :decidingIssuers
        )
        OR (session.refreshToken IS NOT NULL AND session.confirmedAt > :confirmedAfter)
        OR (
            session.refreshToken IS NULL
            AND EXISTS (
                SELECT 1 FROM Identity identity
                WHERE identity.userId = user.id AND identity.issuer IN :decidingIssuers
                AND identity.confirmedAt > :confirmedAfter
            )
        )
    )
    """

private const val WITHOUT_TOKEN =
    """
    session.identityId = NULL, session.tokenProvider = NULL, session.refreshToken = NULL, session.tokenKey = NULL,
    session.nextTokenKey = NULL, session.confirmedAt = NULL, session.askProviderAt = NULL
    """

interface SessionRepository : JpaRepository<Session, String> {

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.session.UsableSession(
            session.id, session.userId, user.isAdministrator, session.signedInAt, session.lastUsedAt, session.keyHash,
            session.askProviderAt
        )
        FROM Session session JOIN User user ON user.id = session.userId
        WHERE (session.keyHash = :keyHash OR session.nextHash = :keyHash) AND session.expiresAt > :now
        AND user.isDisabled = FALSE AND $IS_LET_IN
        """,
    )
    fun findUsableSession(
        keyHash: String,
        now: Long,
        decidingIssuers: Collection<String>,
        confirmedAfter: Long,
    ): UsableSession?

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.session.UsableSessionCount(user.id, COUNT(*))
        FROM Session session JOIN User user ON user.id = session.userId
        WHERE user.id IN :userIds AND session.expiresAt > :now AND $IS_LET_IN
        GROUP BY user.id
        """,
    )
    fun countUsableSessions(
        userIds: Collection<String>,
        now: Long,
        decidingIssuers: Collection<String>,
        confirmedAfter: Long,
    ): List<UsableSessionCount>

    @Query(
        """
        SELECT COUNT(*) > 0 FROM Session session JOIN User user ON user.id = session.userId
        WHERE session.id = :id AND user.isAdministrator = TRUE AND user.isDisabled = FALSE
        """,
    )
    fun isOfAdministrator(id: String): Boolean

    fun findByIdAndKeyHash(
        id: String,
        keyHash: String,
    ): Session?

    fun findByUserIdAndExpiresAtGreaterThanOrderByLastUsedAtDescIdAsc(
        userId: String,
        now: Long,
    ): List<Session>

    /** Changes nothing, and keeps the row until the transaction is over. */
    @Modifying
    @Query("UPDATE Session session SET session.device = session.device WHERE session.id = :id")
    fun lock(id: String)

    @Modifying
    @Query("UPDATE Session session SET session.lastUsedAt = :lastUsedAt WHERE session.id = :id")
    fun updateLastUsedAt(
        id: String,
        lastUsedAt: Long,
    ): Int

    /** The new key becomes the only one. */
    @Modifying
    @Query(
        """
        UPDATE Session session
        SET session.keyHash = session.nextHash, session.nextHash = NULL,
            session.tokenKey = session.nextTokenKey, session.nextTokenKey = NULL
        WHERE session.nextHash = :nextHash
        """,
    )
    fun finishRenewal(nextHash: String)

    /** 0 if the session has another key by now, or its token was locked again. */
    @Modifying
    @Query(
        """
        UPDATE Session session
        SET session.nextHash = :nextHash, session.nextTokenKey = :nextTokenKey, session.expiresAt = :expiresAt
        WHERE session.id = :id AND session.keyHash = :keyHash AND COALESCE(session.tokenKey, '') = :tokenKey
        """,
    )
    fun beginRenewal(
        id: String,
        keyHash: String,
        tokenKey: String,
        nextHash: String,
        nextTokenKey: String?,
        expiresAt: Long,
    ): Int

    @Modifying
    @Query("UPDATE Session session SET session.nextHash = NULL, session.nextTokenKey = NULL WHERE session.id = :id")
    fun cancelRenewal(id: String)

    /** 0 if it has a token already. */
    @Modifying
    @Query(
        """
        UPDATE Session session SET session.nextHash = NULL
        WHERE session.id = :id AND session.keyHash = :keyHash AND session.refreshToken IS NULL
        """,
    )
    fun cancelRenewalWithoutToken(
        id: String,
        keyHash: String,
    ): Int

    @Modifying
    @Query(
        """
        UPDATE Session session
        SET session.identityId = :identityId, session.tokenProvider = :tokenProvider,
            session.refreshToken = :refreshToken, session.tokenKey = :tokenKey, session.nextTokenKey = NULL,
            session.confirmedAt = :confirmedAt, session.askProviderAt = :askProviderAt
        WHERE session.id = :id
        """,
    )
    fun saveToken(
        id: String,
        identityId: String,
        tokenProvider: String,
        refreshToken: String,
        tokenKey: String,
        confirmedAt: Long,
        askProviderAt: Long,
    )

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.session.SealedSessionToken(
            session.tokenProvider, session.confirmedAt, session.refreshToken,
            CASE WHEN session.keyHash = :keyHash THEN session.tokenKey ELSE session.nextTokenKey END,
            identity.issuer, identity.subject, identity.id
        )
        FROM Session session JOIN Identity identity ON identity.id = session.identityId
        WHERE session.id = :id AND (session.keyHash = :keyHash OR session.nextHash = :keyHash)
        AND session.refreshToken IS NOT NULL
        """,
    )
    fun findSealedToken(
        id: String,
        keyHash: String,
    ): SealedSessionToken?

    /** Only one of those who ask at the same time gets 1. */
    @Modifying
    @Query(
        """
        UPDATE Session session SET session.askProviderAt = :askProviderAt
        WHERE session.id = :id AND session.refreshToken = :refreshToken AND session.askProviderAt <= :now
        """,
    )
    fun takeToken(
        id: String,
        refreshToken: String,
        now: Long,
        askProviderAt: Long,
    ): Int

    @Modifying
    @Query(
        """
        UPDATE Session session SET session.askProviderAt = :askProviderAt
        WHERE session.id = :id AND session.refreshToken = :refreshToken
        """,
    )
    fun updateAskProviderAt(
        id: String,
        refreshToken: String,
        askProviderAt: Long,
    )

    /** 0 if the session has ended, or has another token by now. */
    @Modifying
    @Query(
        """
        UPDATE Session session
        SET session.refreshToken = :newRefreshToken, session.confirmedAt = :confirmedAt,
            session.askProviderAt = :askProviderAt
        WHERE session.id = :id AND session.refreshToken = :refreshToken
        """,
    )
    fun replaceToken(
        id: String,
        refreshToken: String,
        newRefreshToken: String,
        confirmedAt: Long,
        askProviderAt: Long,
    ): Int

    /** All that are tied to the same person at the provider, but not those that somebody is asking about now. */
    @Modifying
    @Query(
        """
        UPDATE Session session SET session.askProviderAt = :now
        WHERE session.identityId = :identityId AND session.askProviderAt > :endOfLease
        """,
    )
    fun askSoonAbout(
        identityId: String,
        now: Long,
        endOfLease: Long,
    )

    /** @param refreshToken null for whichever it has */
    @Modifying
    @Query(
        """
        UPDATE Session session SET $WITHOUT_TOKEN
        WHERE session.id = :id AND session.refreshToken = COALESCE(:refreshToken, session.refreshToken)
        AND EXISTS (SELECT 1 FROM User user WHERE user.id = session.userId AND $IS_ADMINISTRATOR_WITH_PASSWORD)
        """,
    )
    fun removeTokenOfAdministrator(
        id: String,
        refreshToken: String?,
    ): Int

    /** @param refreshToken null for whichever it has */
    @Modifying
    @Query(
        """
        DELETE FROM Session session
        WHERE session.id = :id AND session.refreshToken = COALESCE(:refreshToken, session.refreshToken)
        """,
    )
    fun deleteWithToken(
        id: String,
        refreshToken: String?,
    ): Int

    @Modifying
    @Query(
        """
        UPDATE Session session SET $WITHOUT_TOKEN
        WHERE session.refreshToken IS NOT NULL
        AND NOT EXISTS (
            SELECT 1 FROM Identity identity
            WHERE identity.id = session.identityId AND identity.issuer IN :decidingIssuers
        )
        """,
    )
    fun removeTokensOfOthers(decidingIssuers: Collection<String>)

    /** The user is part of the question, so that nobody can end another one's session. */
    @Modifying
    @Query("DELETE FROM Session session WHERE session.id = :id AND session.userId = :userId")
    fun deleteSession(
        id: String,
        userId: String,
    ): Int

    @Modifying
    @Query("DELETE FROM Session session WHERE session.userId = :userId")
    fun deleteSessionsOf(userId: String)

    @Modifying
    @Query("DELETE FROM Session session WHERE session.userId = :userId AND session.id <> :id")
    fun deleteOtherSessions(
        userId: String,
        id: String,
    )

    /** All but the [most] that were used last. */
    @Modifying
    @Query(
        """
        DELETE FROM Session session
        WHERE session.userId = :userId AND session.id NOT IN (
            SELECT kept.id FROM Session kept WHERE kept.userId = :userId
            ORDER BY kept.lastUsedAt DESC, kept.id LIMIT :most
        )
        """,
    )
    fun deleteOldestSessions(
        userId: String,
        most: Int,
    )

    /** Of whoever is this person at the provider, but not of an administrator with a password. */
    @Modifying
    @Query(
        """
        DELETE FROM Session session
        WHERE session.userId IN (
            SELECT user.id FROM User user JOIN Identity identity ON identity.userId = user.id
            WHERE identity.issuer = :issuer AND identity.subject = :subject AND NOT $IS_ADMINISTRATOR_WITH_PASSWORD
        )
        """,
    )
    fun deleteSessionsOfPerson(
        issuer: String,
        subject: String,
    )

    @Modifying
    @Query("DELETE FROM Session session WHERE session.expiresAt <= :now")
    fun deleteExpired(now: Long)
}
