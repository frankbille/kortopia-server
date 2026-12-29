package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.key.SealedTokens
import dk.frankbille.kortopia.server.key.Secret
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

/**
 * The refresh tokens that a provider can be asked with about a session.
 *
 * A token can be used once, and the answer has the next one. So only one asks at a time, and whatever is written here
 * says which token it is about: when that isn't the session's token any more, nothing happens.
 */
@Service
class SessionTokenService(
    private val sessionRepository: SessionRepository,
    private val clock: Clock,
) {

    /**
     * The token, if this is the one to use it. Nobody else gets it until [LEASE] is over, which is long after this one
     * is done.
     */
    @Transactional
    fun takeToken(
        sessionId: String,
        key: String,
    ): OpenedToken? {
        val token = openToken(sessionId, key) ?: return null
        val now = clock.millis()
        val taken = sessionRepository.takeToken(sessionId, token.sealedToken, now, now + LEASE.toMillis())
        return token.takeIf { taken == 1 }
    }

    /** Before the session is ended: no other token can be saved until the transaction is over. */
    @Transactional
    fun keepToken(
        sessionId: String,
        key: String,
    ): OpenedToken? {
        sessionRepository.lock(sessionId)
        return openToken(sessionId, key)
    }

    private fun openToken(
        sessionId: String,
        key: String,
    ): OpenedToken? {
        val sealed = sessionRepository.findSealedToken(sessionId, Keys.hash(key)) ?: return null
        val tokenKey =
            sealed.sealedTokenKey
                ?.let { SealedTokens.open(it, SealedTokens.deriveKey(key), sessionId) }
        val token = tokenKey?.let { SealedTokens.open(sealed.sealedToken, it, sessionId) }
        if (token == null) {
            postponeWhatCannotBeOpened(sessionId, sealed.sealedToken)
            return null
        }
        return OpenedToken(
            sessionId = sessionId,
            provider = sealed.provider,
            issuer = sealed.issuer,
            subject = sealed.subject,
            identityId = sealed.identityId,
            confirmedAt = sealed.confirmedAt,
            sealedToken = sealed.sealedToken,
            tokenKey = tokenKey,
            token = Secret(String(token)),
        )
    }

    /** As after going back to an older version, which renews keys and knows nothing of tokens. No other way leads here. */
    private fun postponeWhatCannotBeOpened(
        sessionId: String,
        sealedToken: String,
    ) {
        log.warn(
            "The provider can't be asked about a session: its token can't be opened. It ends when its days are over",
        )
        sessionRepository.updateAskProviderAt(sessionId, sealedToken, findNextQuestion())
    }

    /** The provider couldn't answer. */
    @Transactional
    fun askLater(token: OpenedToken) =
        sessionRepository.updateAskProviderAt(token.sessionId, token.sealedToken, findNextQuestion())

    /**
     * The provider has answered. False if the session has ended while we asked: then nobody else knows of the new token.
     *
     * @param nextToken null if the same one can be used again
     */
    @Transactional
    fun saveAnswer(
        token: OpenedToken,
        nextToken: Secret?,
        isConfirmed: Boolean,
    ): Boolean {
        val nextSealedToken =
            nextToken
                ?.let { SealedTokens.seal(it.value.toByteArray(), token.tokenKey, token.sessionId) }
                ?: token.sealedToken
        val replaced =
            sessionRepository.replaceToken(
                id = token.sessionId,
                refreshToken = token.sealedToken,
                newRefreshToken = nextSealedToken,
                confirmedAt = if (isConfirmed) clock.millis() else token.confirmedAt,
                askProviderAt = findNextQuestion(),
            )
        return replaced == 1
    }

    /** False if it has ended already, or has another token by now. */
    @Transactional
    fun endSessionWithToken(token: OpenedToken): Boolean = endSession(token.sessionId, token.sealedToken)

    /** Whichever token it has by now. */
    @Transactional
    fun endSession(token: OpenedToken) {
        endSession(token.sessionId, null)
    }

    /**
     * An administrator with a password stays signed in, as no group decides about them. There is just nothing to ask
     * with any more.
     */
    private fun endSession(
        sessionId: String,
        sealedToken: String?,
    ): Boolean {
        val stayedSignedIn = sessionRepository.removeTokenOfAdministrator(sessionId, sealedToken)
        val ended = sessionRepository.deleteWithToken(sessionId, sealedToken)
        return stayedSignedIn + ended > 0
    }

    /** The provider is asked about them the next time they are used, unless that is going on. */
    @Transactional
    fun askSoonAboutOthers(token: OpenedToken) {
        val now = clock.millis()
        sessionRepository.askSoonAbout(token.identityId, now, now + LEASE.toMillis())
    }

    private fun findNextQuestion(): Long = clock.millis() + TIME_BETWEEN_QUESTIONS.toMillis()

    companion object {

        /** So soon is somebody out who uses the app. */
        val TIME_BETWEEN_QUESTIONS: Duration = Duration.ofHours(1)

        private val LEASE: Duration = Duration.ofMinutes(5)
        private val log = LoggerFactory.getLogger(SessionTokenService::class.java)!!
    }
}
