package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.exceptions.ErrorCode.USE_PROVIDER
import dk.frankbille.kortopia.server.exceptions.ErrorCode.WRONG_LOGIN
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.NotSignedInException
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.key.SealedTokens
import dk.frankbille.kortopia.server.key.Secret
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.user.IdentityService
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionOperations
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val MOST_SESSIONS = 50

/** When a session was last used is only known to within an hour, or every request would write to the database. */
private val PRECISION_OF_LAST_USED = TimeUnit.HOURS.toMillis(1)

/** What the app is signed in with. The sessions of the backoffice are in [BackofficeSessionService]. */
@Service
class SessionService(
    private val sessionRepository: SessionRepository,
    private val membershipService: MembershipService,
    private val userService: UserService,
    private val identityService: IdentityService,
    private val transaction: TransactionOperations,
    private val clock: Clock,
    properties: KortopiaProperties,
) {

    private val lifetime = Duration.ofDays(properties.sessionDays).toMillis()

    /**
     * Null if the [user] got another password, was turned off or was deleted since they were looked up: checking a
     * password takes a while, and a session must not begin after an administrator has ended them all. Whoever comes last
     * waits for the other.
     *
     * @param person who the provider said it is, just now. Without it, they came with a password. That isn't always
     * enough, and neither is a provider without a group when another one decides: see [MembershipService]
     */
    fun beginSession(
        user: User,
        device: String,
        person: ProviderPerson? = null,
    ): SessionKey? {
        val now = clock.millis()
        val cameByDecidingProvider = person != null && membershipService.isDecidedBy(person.issuer)
        if (!cameByDecidingProvider && !membershipService.allowsOtherWays(user.id)) {
            throw ProviderRequiredException()
        }
        val key = Keys.create(Keys.SESSION_PREFIX)
        val token = person?.refreshToken?.takeIf { cameByDecidingProvider }
        val session =
            Session(
                id = UUID.randomUUID().toString(),
                userId = user.id,
                keyHash = Keys.hash(key),
                device = device,
                signedInAt = now,
                lastUsedAt = now,
                expiresAt = now + lifetime,
            )
        val hasBegun = transaction.execute { saveNewSession(user, session, key, person, token) }
        if (!hasBegun) {
            return null
        }
        val endOfMembership = membershipService.findEnd(user.id, if (token == null) null else now)
        return SessionKey(key, findEarliest(session.expiresAt, endOfMembership))
    }

    private fun saveNewSession(
        user: User,
        session: Session,
        key: String,
        person: ProviderPerson?,
        token: Secret?,
    ): Boolean {
        if (!userService.keepUnchanged(user)) {
            return false
        }
        sessionRepository.saveAndFlush(session)
        userService.recordActivity(user.id, session.signedInAt)
        if (person != null && !saveToken(session.id, user.id, key, person, token)) {
            throw NoLongerThatPersonException()
        }
        sessionRepository.deleteOldestSessions(user.id, MOST_SESSIONS)
        return true
    }

    /**
     * For a user who is signed in and has just added the [person]: from now on the provider can be asked about this
     * session too. False if it has a token already, or the provider doesn't decide anything. Then the new one isn't
     * kept.
     */
    @Transactional
    fun addToken(
        signedInUser: SignedInUser,
        key: String,
        person: ProviderPerson,
    ): Boolean {
        val token = person.refreshToken?.takeIf { membershipService.isDecidedBy(person.issuer) }
        // A new key that was made and isn't used can't open the token, and the app has shown that it doesn't have it.
        val hadNoToken = sessionRepository.cancelRenewalWithoutToken(signedInUser.sessionId, Keys.hash(key)) == 1
        return hadNoToken &&
            saveToken(signedInUser.sessionId, signedInUser.userId, key, person, token) &&
            token != null
    }

    /** False if the user isn't that person any more. */
    private fun saveToken(
        sessionId: String,
        userId: String,
        key: String,
        person: ProviderPerson,
        token: Secret?,
    ): Boolean {
        val identity =
            identityService
                .findIdentity(person.issuer, person.subject)
                ?.takeIf { it.userId == userId }
                ?: return false
        identityService.changeHasRefreshToken(identity, token != null)
        if (token == null) {
            return true
        }
        val tokenKey = SealedTokens.createKey()
        val now = clock.millis()
        sessionRepository.saveToken(
            id = sessionId,
            identityId = identity.id,
            tokenProvider = person.provider,
            refreshToken = SealedTokens.seal(token.value.toByteArray(), tokenKey, sessionId),
            tokenKey = SealedTokens.seal(tokenKey, SealedTokens.deriveKey(key), sessionId),
            confirmedAt = now,
            askProviderAt = now + SessionTokenService.TIME_BETWEEN_QUESTIONS.toMillis(),
        )
        return true
    }

    /** Whose [key] it is, or null when it can't be used, or no longer. */
    fun authenticate(key: String): SignedInUser? {
        val keyHash = Keys.hash(key)
        val now = clock.millis()
        val session =
            sessionRepository.findUsableSession(
                keyHash = keyHash,
                now = now,
                decidingIssuers = membershipService.decidingIssuers,
                confirmedAfter = membershipService.findOldestGoodAnswer(),
            ) ?: return null
        if (session.keyHash != keyHash) {
            // The phone has the new key and uses it: the old one is over.
            transaction.executeWithoutResult { sessionRepository.finishRenewal(keyHash) }
        }
        if (now - session.lastUsedAt > PRECISION_OF_LAST_USED) {
            transaction.executeWithoutResult { recordUse(session, now) }
        }
        return SignedInUser(
            userId = session.userId,
            sessionId = session.sessionId,
            isAdministrator = session.isAdministrator,
            signedInAt = session.signedInAt,
            askProviderAt = session.askProviderAt,
        )
    }

    /** Not when the session has ended meanwhile, as their user may be gone too. */
    private fun recordUse(
        session: UsableSession,
        now: Long,
    ) {
        if (sessionRepository.updateLastUsedAt(session.sessionId, now) == 1) {
            userService.recordActivity(session.userId, now)
        }
    }

    fun isOfAdministrator(sessionId: String): Boolean = sessionRepository.isOfAdministrator(sessionId)

    /**
     * The old key goes on working until the new one is used, in case the answer never arrives. Both can open the
     * provider's token until then. If a newer key is in use already, the [oldKey] is over, also for this.
     */
    fun renewKey(
        signedInUser: SignedInUser,
        oldKey: String,
    ): SessionKey {
        val key = Keys.create(Keys.SESSION_PREFIX)
        val expiresAt = clock.millis() + lifetime
        val confirmedAt = transaction.execute { saveNextKey(signedInUser.sessionId, oldKey, key, expiresAt) }
        return SessionKey(key, findEarliest(expiresAt, membershipService.findEnd(signedInUser.userId, confirmedAt)))
    }

    /** Gives the provider's last good answer for this session, if it can be asked about it. */
    private fun saveNextKey(
        sessionId: String,
        oldKey: String,
        key: String,
        expiresAt: Long,
    ): Long? {
        val session = sessionRepository.findByIdAndKeyHash(sessionId, Keys.hash(oldKey)) ?: throw NotSignedInException()
        val nextTokenKey =
            session.tokenKey
                ?.let { SealedTokens.open(it, SealedTokens.deriveKey(oldKey), sessionId) }
                ?.let { SealedTokens.seal(it, SealedTokens.deriveKey(key), sessionId) }
        // The old key is asked for again, as the new one can have been used in between.
        val renewed =
            sessionRepository.beginRenewal(
                id = sessionId,
                keyHash = Keys.hash(oldKey),
                tokenKey = session.tokenKey.orEmpty(),
                nextHash = Keys.hash(key),
                nextTokenKey = nextTokenKey,
                expiresAt = expiresAt,
            )
        if (renewed == 0) {
            throw NotSignedInException()
        }
        return session.confirmedAt.takeIf { session.tokenKey != null }
    }

    fun findSessions(userId: String): List<SessionInfo> {
        val endOfMembership = membershipService.findEnd(userId)
        return sessionRepository
            .findByUserIdAndExpiresAtGreaterThanOrderByLastUsedAtDescIdAsc(userId, clock.millis())
            .map { session ->
                val confirmedAt = session.confirmedAt
                val end =
                    if (endOfMembership == null || confirmedAt == null) {
                        endOfMembership
                    } else {
                        membershipService.findEndAfter(confirmedAt)
                    }
                SessionInfo(
                    id = session.id,
                    device = session.device,
                    signedInAt = session.signedInAt,
                    lastUsedAt = session.lastUsedAt,
                    expiresAt = findEarliest(session.expiresAt, end),
                )
            }
    }

    /** Those that can still be used. */
    fun findUsableSessions(userId: String): List<SessionInfo> {
        val now = clock.millis()
        return findSessions(userId).filter { it.expiresAt > now }
    }

    /** How many of those there are, for each of the users that has any. */
    fun countUsableSessions(userIds: Collection<String>): Map<String, Long> =
        sessionRepository
            .countUsableSessions(
                userIds = userIds,
                now = clock.millis(),
                decidingIssuers = membershipService.decidingIssuers,
                confirmedAfter = membershipService.findOldestGoodAnswer(),
            ).associate { it.userId to it.count }

    /** False if the user has no such session. */
    @Transactional
    fun endSession(
        userId: String,
        sessionId: String,
    ): Boolean = sessionRepository.deleteSession(sessionId, userId) > 0

    /** On all devices. What the provider can be asked with goes too, as it is in the same row. */
    @Transactional
    fun endSessions(userId: String) = sessionRepository.deleteSessionsOf(userId)

    /**
     * Also a new key for this session that isn't used yet: somebody else with a copy of the old key can have asked for
     * it.
     */
    @Transactional
    fun endOtherSessions(
        userId: String,
        sessionId: String,
    ) {
        sessionRepository.deleteOtherSessions(userId, sessionId)
        sessionRepository.cancelRenewal(sessionId)
    }

    /** Of whoever is this person at the provider, as it says that they may not use the app. */
    @Transactional
    fun endSessionsOfPerson(
        issuer: String,
        subject: String,
    ) = sessionRepository.deleteSessionsOfPerson(issuer, subject)

    @Transactional
    fun deleteExpiredSessions() {
        sessionRepository.deleteExpired(clock.millis())
        // When the setting was emptied, there is nothing to ask the provider about any more.
        sessionRepository.removeTokensOfOthers(membershipService.decidingIssuers)
    }

    private fun findEarliest(
        expiresAt: Long,
        end: Long?,
    ): Long = if (end == null) expiresAt else minOf(expiresAt, end)
}

class ProviderRequiredException :
    ErrorCodeException(
        "Sign in with the provider that decides who may use this server",
        USE_PROVIDER,
        HttpStatus.FORBIDDEN,
    )

class NoLongerThatPersonException : ErrorCodeException("Sign in again", WRONG_LOGIN, HttpStatus.UNAUTHORIZED)
