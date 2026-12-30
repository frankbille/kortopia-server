package dk.frankbille.kortopia.server.user

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.UUID

/** Which people at the providers the users are. */
@Service
class IdentityService(
    private val identityRepository: IdentityRepository,
    private val pastIdentityRepository: PastIdentityRepository,
    private val clock: Clock,
) {

    fun findIdentities(userId: String): List<Identity> = identityRepository.findByUserIdOrderByCreatedAtAsc(userId)

    fun findIdentity(
        issuer: String,
        subject: String,
    ): Identity? = identityRepository.findByIssuerAndSubject(issuer, subject)

    /** Is there a person at this provider tied to the user? */
    fun isKnownAt(
        issuer: String,
        userId: String,
    ): Boolean = identityRepository.existsByUserIdAndIssuer(userId, issuer)

    fun wasTiedTo(
        userId: String,
        issuer: String,
        subject: String,
    ): Boolean = pastIdentityRepository.existsById(PastIdentityId(userId, issuer, subject))

    /** Has this provider given anybody a refresh token? */
    fun hasGivenRefreshTokens(issuer: String): Boolean = identityRepository.existsByIssuerAndHasRefreshTokenTrue(issuer)

    @Transactional(propagation = MANDATORY)
    fun addIdentity(
        userId: String,
        issuer: String,
        subject: String,
        provider: String,
        email: String?,
        picture: String?,
    ) {
        val now = clock.millis()
        identityRepository.saveAndFlush(
            Identity(
                id = UUID.randomUUID().toString(),
                userId = userId,
                issuer = issuer,
                subject = subject,
                provider = provider,
                email = email,
                createdAt = now,
                confirmedAt = now,
                picture = picture,
            ),
        )
    }

    @Transactional(propagation = MANDATORY)
    fun changeHasRefreshToken(
        identity: Identity,
        hasRefreshToken: Boolean,
    ) = identityRepository.updateHasRefreshToken(identity.id, hasRefreshToken)

    /** @param picture where the provider said just now that it is, or null if they have none */
    @Transactional
    fun changePicture(
        issuer: String,
        subject: String,
        picture: String?,
    ) = identityRepository.updatePicture(issuer, subject, picture)

    /** The provider said just now that they may use the app. */
    @Transactional
    fun confirm(
        issuer: String,
        subject: String,
    ) = identityRepository.updateConfirmedAt(issuer, subject, clock.millis())

    /** The provider said just now that they may not. */
    @Transactional(propagation = MANDATORY)
    fun takeBackConfirmation(
        issuer: String,
        subject: String,
    ) = identityRepository.updateConfirmedAt(issuer, subject, null)

    /** The same, unless they have signed in there since [lastConfirmedAt]. */
    @Transactional(propagation = MANDATORY)
    fun takeBackConfirmation(
        identityId: String,
        lastConfirmedAt: Long,
    ) = identityRepository.clearConfirmation(identityId, lastConfirmedAt)

    /** Before a person is no longer tied to the user. */
    @Transactional(propagation = MANDATORY)
    fun rememberIdentities(userId: String) = pastIdentityRepository.saveIdentitiesOf(userId)

    @Transactional(propagation = MANDATORY)
    fun removeIdentity(identity: Identity) = identityRepository.deleteIdentity(identity.id)

    @Transactional(propagation = MANDATORY)
    fun removeIdentities(userId: String) = identityRepository.deleteIdentitiesOf(userId)
}
