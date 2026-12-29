package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.web.safeText
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.util.UUID

private const val LONGEST_NAME = 60
private const val NAME_OF_THE_NAMELESS = "administrator"
private const val MOST_WITHOUT_USER = 100
private val TIME_TO_REMEMBER = Duration.ofDays(365)

/**
 * Who is signed in to the backoffice. It has nothing to do with the app's sessions: another table, another kind of key,
 * and the key is in a cookie. A session ends [LIFETIME] after signing in, however much it is used, because that is when
 * the groups were read.
 */
@Service
class BackofficeSessionService(
    private val backofficeSessionRepository: BackofficeSessionRepository,
    private val knownBackofficeAdministratorRepository: KnownBackofficeAdministratorRepository,
    private val properties: KortopiaProperties,
    private val clock: Clock,
) {

    /** Only for somebody who was in the [administratorsGroup] a moment ago. Gives the key. */
    @Transactional
    fun beginSession(
        person: ProviderPerson,
        administratorsGroup: String,
    ): String {
        val key = Keys.create(Keys.BACKOFFICE_PREFIX)
        val now = clock.millis()
        val name =
            person.name
                ?.take(LONGEST_NAME)
                ?.ifBlank { null }
                ?: NAME_OF_THE_NAMELESS
        backofficeSessionRepository.save(
            BackofficeSession(
                id = UUID.randomUUID().toString(),
                keyHash = Keys.hash(key),
                provider = person.provider,
                issuer = person.issuer,
                subject = person.subject,
                administratorsGroup = administratorsGroup,
                name = name,
                signedInAt = now,
                expiresAt = now + LIFETIME.toMillis(),
            ),
        )
        knownBackofficeAdministratorRepository.saveSignIn(person.issuer, person.subject, publicNameOf(name), now)
        return key
    }

    /** Null when the settings have changed since, or when the user they have here was turned off. */
    fun authenticate(key: String): BackofficeAdministrator? {
        if (key.length > Keys.LONGEST || !key.startsWith(Keys.BACKOFFICE_PREFIX)) {
            return null
        }
        val session = backofficeSessionRepository.findUsableSession(Keys.hash(key), clock.millis()) ?: return null
        val provider = properties.backofficeProviders[session.provider] ?: return null
        if (provider.issuer != session.issuer || provider.adminsGroup != session.administratorsGroup) {
            return null
        }
        return BackofficeAdministrator(
            sessionId = session.id,
            name = session.name,
            issuer = session.issuer,
            subject = session.subject,
        )
    }

    fun exists(sessionId: String): Boolean = backofficeSessionRepository.existsById(sessionId)

    @Transactional
    fun endSession(sessionId: String) = backofficeSessionRepository.deleteSession(sessionId)

    /**
     * Everywhere they are signed in to the backoffice. The provider says that they are no longer an administrator.
     */
    @Transactional
    fun endSessionsOfPerson(
        issuer: String,
        subject: String,
    ) {
        backofficeSessionRepository.deleteSessionsOfPerson(issuer, subject)
        knownBackofficeAdministratorRepository.deletePerson(issuer, subject)
    }

    /**
     * Everywhere the user is signed in to the backoffice. Their group may still let them in again.
     *
     * @param exceptSessionId the one that it is done in
     */
    @Transactional
    fun endSessionsOfUser(
        userId: String,
        exceptSessionId: String? = null,
    ) = backofficeSessionRepository.deleteSessionsOfUser(userId, exceptSessionId.orEmpty())

    /** They have been in the backoffice within a year, and have no user here. */
    fun findAdministratorsWithoutUser(): List<KnownBackofficeAdministrator> =
        knownBackofficeAdministratorRepository.findWithoutUser(Limit.of(MOST_WITHOUT_USER))

    /** Which of the users have been in the backoffice. */
    fun findAdministratorsAmong(userIds: Collection<String>): Set<String> =
        knownBackofficeAdministratorRepository.findUserIdsAmong(userIds)

    @Transactional
    fun deleteExpiredSessions() {
        val now = clock.millis()
        backofficeSessionRepository.deleteExpired(now)
        // Nobody says so when somebody never comes back.
        knownBackofficeAdministratorRepository.deleteOlderThan(now - TIME_TO_REMEMBER.toMillis())
    }

    companion object {

        val LIFETIME: Duration = Duration.ofHours(8)

        /**
         * The name somebody has at the provider, for others to see. Many providers have the email as the name, and only
         * what is before the "@" is shown.
         */
        fun publicNameOf(name: String): String =
            safeText(name.substringBefore('@'), LONGEST_NAME).ifEmpty { NAME_OF_THE_NAMELESS }
    }
}
