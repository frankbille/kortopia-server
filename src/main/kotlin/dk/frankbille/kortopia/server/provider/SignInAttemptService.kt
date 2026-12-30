package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.key.SealedTokens
import dk.frankbille.kortopia.server.session.ProviderPerson
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

private val TIME_AT_PROVIDER = Duration.ofMinutes(10)
private val TIME_FOR_APP = Duration.ofMinutes(2)

/** The sign-ins that are under way. Each step is one transaction, so that a step can only be taken once. */
@Service
class SignInAttemptService(
    private val signInAttemptRepository: SignInAttemptRepository,
    private val clock: Clock,
) {

    @Transactional
    fun saveNewAttempt(newAttempt: NewSignInAttempt) {
        signInAttemptRepository.save(
            SignInAttempt(
                stateHash = Keys.hash(newAttempt.state),
                provider = newAttempt.provider,
                nonce = newAttempt.nonce,
                verifier = newAttempt.verifier,
                browserHash = Keys.hash(newAttempt.browser),
                appChallenge = newAttempt.appChallenge,
                appState = newAttempt.appState,
                expiresAt = clock.millis() + TIME_AT_PROVIDER.toMillis(),
                isForBackoffice = newAttempt.isForBackoffice,
            ),
        )
    }

    /** One that was begun with this provider, and that nobody has come back to yet. */
    fun findAttempt(
        provider: String,
        state: String,
    ): SignInAttempt? =
        signInAttemptRepository.findByStateHashAndProviderAndCodeHashIsNullAndExpiresAtGreaterThan(
            stateHash = Keys.hash(state),
            provider = provider,
            now = clock.millis(),
        )

    /** Gives the code that the app can fetch the [person] with. Null if somebody else came back with the same attempt. */
    @Transactional
    fun savePerson(
        attempt: SignInAttempt,
        person: ProviderPerson,
    ): String? {
        val code = Keys.create()
        val refreshToken =
            person.refreshToken
                ?.let { SealedTokens.seal(it.value.toByteArray(), SealedTokens.deriveKey(code), attempt.stateHash) }
        val saved =
            signInAttemptRepository.savePerson(
                stateHash = attempt.stateHash,
                codeHash = Keys.hash(code),
                issuer = person.issuer,
                subject = person.subject,
                email = person.email,
                isEmailVerified = person.isEmailVerified,
                preferredName = person.name,
                isInUsersGroup = person.isInUsersGroup,
                refreshToken = refreshToken,
                picture = person.picture?.address,
                expiresAt = clock.millis() + TIME_FOR_APP.toMillis(),
            )
        return code.takeIf { saved == 1 }
    }

    /** The attempt that has this code, for the first one who asks. After this it is gone, whatever comes next. */
    @Transactional
    fun takeFinishedAttempt(code: String): SignInAttempt? =
        signInAttemptRepository
            .findFinished(Keys.hash(code), clock.millis())
            ?.takeIf { signInAttemptRepository.deleteAttempt(it.stateHash) == 1 }

    /** False if it is gone already. */
    @Transactional
    fun removeAttempt(attempt: SignInAttempt): Boolean = signInAttemptRepository.deleteAttempt(attempt.stateHash) == 1

    @Transactional
    fun removeAttemptsOfPerson(
        issuer: String,
        subject: String,
    ) = signInAttemptRepository.deleteAttemptsOfPerson(issuer, subject)

    @Transactional
    fun deleteExpiredAttempts() = signInAttemptRepository.deleteExpired(clock.millis())
}
