package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.user.IdentityService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionOperations

/**
 * What the groups at a provider mean. They are read each time somebody comes back from it, whatever they came for. What
 * they say about the app and about the backoffice counts at once, for both.
 */
@Service
class ProviderGroupService(
    private val metadataCache: ProviderMetadataCache,
    private val identityService: IdentityService,
    private val sessionService: SessionService,
    private val backofficeSessionService: BackofficeSessionService,
    private val signInAttemptService: SignInAttemptService,
    private val transaction: TransactionOperations,
) {

    /** For the one who signs in, and for where they are signed in already. */
    fun applyGroups(statement: ProviderStatement): ProviderStatement {
        val person = statement.person
        val groups = statement.groups
        val provider = metadataCache.getProvider(person.provider)
        if (provider.asksForGroups && groups == null) {
            log.warn(
                "{} said nothing about groups: there is no claim '{}'. Does it know the scope '{}', and did the " +
                    "person allow it?",
                person.provider,
                provider.groupsClaimOrDefault,
                provider.groupsScopeOrDefault,
            )
        }
        val isInUsersGroup =
            if (provider.usersGroup.isBlank()) null else groups.orEmpty().contains(provider.usersGroup)
        if (isInUsersGroup != false) {
            identityService.confirm(person.issuer, person.subject)
        } else if (groups != null) {
            // Not when nothing was said: that is no reason to end the others.
            refuse(person.issuer, person.subject)
        }
        if (groups != null && provider.adminsGroup !in groups) {
            backofficeSessionService.endSessionsOfPerson(person.issuer, person.subject)
        }
        return ProviderStatement(person.copy(isInUsersGroup = isInUsersGroup), groups)
    }

    /**
     * The provider was asked just now, and they aren't in the group. What they are signed in on ends, and what they had
     * begun. Their portfolio stays.
     */
    fun refuse(
        issuer: String,
        subject: String,
    ) = transaction.executeWithoutResult {
        identityService.takeBackConfirmation(issuer, subject)
        sessionService.endSessionsOfPerson(issuer, subject)
        signInAttemptService.removeAttemptsOfPerson(issuer, subject)
    }

    private companion object {

        val log = LoggerFactory.getLogger(ProviderGroupService::class.java)!!
    }
}
